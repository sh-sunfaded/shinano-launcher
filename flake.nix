{
  description = "Shinano Launcher のビルド環境(Android SDK・JDK・adb)";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { nixpkgs, ... }:
    let
      # Android SDK の Linux 版は x86_64 だけ。
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = {
          allowUnfree = true;
          # この環境を使うと、Android SDK の利用規約に同意したことになる。
          # https://developer.android.com/studio/terms
          android_sdk.accept_license = true;
        };
      };

      # AGP 9.5 の既定の版。build.gradle.kts の compileSdk を変えたら platformVersions も変える。
      buildTools = "36.0.0";
      sdk = (pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37.1" "36" ]; # アプリ本体、tools/testnotifier
        buildToolsVersions = [ buildTools ];
        includeEmulator = false;
        includeSystemImages = false;
        includeNDK = false;
        includeCmake = false;
      }).androidsdk;
      sdkRoot = "${sdk}/libexec/android-sdk";

      # Gradle の実行は 25(gradle/gradle-daemon-jvm.properties)、コンパイルは 17(jvmToolchain)。
      jdks = [ pkgs.jdk25 pkgs.jdk17 ];
    in
    {
      devShells.${system}.default = pkgs.mkShell {
        packages = [ sdk pkgs.jdk25 ];

        JAVA_HOME = pkgs.jdk25.home;
        ANDROID_HOME = sdkRoot;
        # NixOS では、Gradle が取ってくる JDK と aapt2 は動かない。Nix のものを使わせる。
        GRADLE_OPTS = pkgs.lib.concatStringsSep " " [
          "-Dorg.gradle.project.org.gradle.java.installations.auto-download=false"
          "-Dorg.gradle.project.org.gradle.java.installations.paths=${pkgs.lib.concatMapStringsSep "," (jdk: jdk.home) jdks}"
          "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdkRoot}/build-tools/${buildTools}/aapt2"
        ];
      };
    };
}
