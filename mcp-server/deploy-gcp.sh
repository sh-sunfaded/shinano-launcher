#!/usr/bin/env bash
# Shinano MCP サーバを Google Cloud Run に公開する。もう一度実行すると、キーとデータはそのままで、サーバだけを更新する。
# 使い方: ./deploy-gcp.sh <プロジェクトID> [リージョン(既定 asia-northeast1)]
set -euo pipefail

PROJECT="${1:?usage: ./deploy-gcp.sh PROJECT_ID [REGION]}"
REGION="${2:-asia-northeast1}"
SERVICE=shinano-mcp
SA_NAME=shinano-mcp
SA="$SA_NAME@$PROJECT.iam.gserviceaccount.com"
BUCKET="$PROJECT-shinano-mcp"
cd "$(dirname "$0")"

gc() { gcloud --project="$PROJECT" --quiet "$@"; }

NUMBER="$(gc projects describe "$PROJECT" --format='value(projectNumber)')"
BUILD_SA="$NUMBER-compute@developer.gserviceaccount.com"

cat <<MSG
プロジェクト $PROJECT($REGION)に、次を作る(すでにあるものは作り直さない):
  - Cloud Run サービス $SERVICE: インターネットに公開。中身はキーがないと読めない
  - 非公開のバケット gs://$BUCKET: 方針・集計・メモの保存先。消したメモが残らないよう、「削除(復元可能)」はオフにする
  - Secret Manager の shinano-launcher-token / shinano-muse-token: キー(自動で作る)
  - サービスアカウント $SA: 上のバケットとキーだけを使える
  - 必要な API の有効化と、$BUILD_SA への Cloud Run のビルド権限(roles/run.builder)
MSG
read -r -p "続けるなら y: " answer
[ "$answer" = y ] || { echo "中止した。何も変えていない。"; exit 1; }

gc services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com \
  secretmanager.googleapis.com storage.googleapis.com iam.googleapis.com compute.googleapis.com

gc iam service-accounts describe "$SA" >/dev/null 2>&1 ||
  gc iam service-accounts create "$SA_NAME" --display-name="Shinano MCP server"

gc storage buckets describe "gs://$BUCKET" >/dev/null 2>&1 ||
  gc storage buckets create "gs://$BUCKET" --location="$REGION" --uniform-bucket-level-access --public-access-prevention
# 復元用の写しが残ると、期限で消したメモの本文が、さらに 7 日残る。
gc storage buckets update "gs://$BUCKET" --clear-soft-delete

# 作りたてのサービスアカウントは、権限を付けられるまで少しかかることがある。
retry() {
  local i
  for i in 1 2 3 4 5; do
    "$@" >/dev/null && return 0
    sleep "${RETRY_WAIT:-5}"
  done
  echo "失敗した: $*" >&2
  return 1
}

retry gc storage buckets add-iam-policy-binding "gs://$BUCKET" --member="serviceAccount:$SA" --role=roles/storage.objectUser
for secret in shinano-launcher-token shinano-muse-token; do
  gc secrets describe "$secret" >/dev/null 2>&1 || gc secrets create "$secret" --replication-policy=automatic
  # キーは画面に出さない。
  [ -n "$(gc secrets versions list "$secret" --filter=state=ENABLED --limit=1 --format='value(name)')" ] ||
    openssl rand -hex 32 | tr -d '\n' | gc secrets versions add "$secret" --data-file=-
  retry gc secrets add-iam-policy-binding "$secret" --member="serviceAccount:$SA" --role=roles/secretmanager.secretAccessor
done
retry gc projects add-iam-policy-binding "$PROJECT" --member="serviceAccount:$BUILD_SA" --role=roles/run.builder --condition=None

# データはファイルなので 1 台だけにする。uid/gid 1000 は Dockerfile の node ユーザー。
gc run deploy "$SERVICE" --source=. --region="$REGION" \
  --service-account="$SA" --allow-unauthenticated \
  --min-instances=0 --max-instances=1 --memory=512Mi --cpu=1 \
  --execution-environment=gen2 \
  --clear-volumes --clear-volume-mounts \
  --add-volume="name=data,type=cloud-storage,bucket=$BUCKET,mount-options=uid=1000;gid=1000;file-mode=600;dir-mode=700" \
  --add-volume-mount="volume=data,mount-path=/data" \
  --set-secrets="LAUNCHER_TOKEN=shinano-launcher-token:latest,MUSE_TOKEN=shinano-muse-token:latest"

URL="$(gc run services describe "$SERVICE" --region="$REGION" --format='value(status.url)')"
curl -fsS "$URL/health" && echo

cat <<MSG

公開した。Muse のカスタムコネクタに設定する:
  URL : $URL/mcp
  キー: 次のコマンドで表示する(人に見せない)
        gcloud --project=$PROJECT secrets versions access latest --secret=shinano-muse-token
MSG
