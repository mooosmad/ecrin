#!/usr/bin/env bash
set -euo pipefail
umask 077

project_dir=$(cd -- "$(dirname -- "$0")" && pwd)
sdk_dir=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-"$HOME/Library/Android/sdk"}}
platform=${VERROU_ANDROID_PLATFORM:-android-37.0}
build_tools="$sdk_dir/build-tools/${VERROU_BUILD_TOOLS:-36.0.0}"
android_jar="$sdk_dir/platforms/$platform/android.jar"
source_dir="$project_dir/app/src/main"
build_dir="$project_dir/build"

if [[ ! -r "$android_jar" ]]; then
    printf 'SDK Android introuvable : %s\n' "$android_jar" >&2
    exit 1
fi

for tool in aapt2 d8 zipalign apksigner; do
    if [[ ! -x "$build_tools/$tool" ]]; then
        printf 'Outil Android introuvable : %s\n' "$build_tools/$tool" >&2
        exit 1
    fi
done

if [[ -n ${JAVA_HOME:-} ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

for tool in java javac jar keytool zip; do
    if ! command -v "$tool" >/dev/null; then
        printf 'Outil introuvable dans PATH : %s\n' "$tool" >&2
        exit 1
    fi
done

mkdir -p "$build_dir"
scratch_dir=$(mktemp -d "$build_dir/.verrou-pixel.XXXXXX")
trap 'rm -rf -- "$scratch_dir"' EXIT
mkdir -p "$scratch_dir/generated" "$scratch_dir/classes" "$scratch_dir/dex"

"$build_tools/aapt2" compile --dir "$source_dir/res" -o "$scratch_dir/resources.zip"
"$build_tools/aapt2" link \
    -I "$android_jar" \
    --manifest "$source_dir/AndroidManifest.xml" \
    --java "$scratch_dir/generated" \
    -o "$scratch_dir/unsigned.apk" \
    "$scratch_dir/resources.zip"

java_sources=()
while IFS= read -r -d '' file; do
    java_sources+=("$file")
done < <(find "$source_dir/java" "$scratch_dir/generated" -type f -name '*.java' -print0)

javac --release 8 -Xlint:-options -encoding UTF-8 -classpath "$android_jar" \
    -d "$scratch_dir/classes" "${java_sources[@]}"
jar cf "$scratch_dir/classes.jar" -C "$scratch_dir/classes" .
"$build_tools/d8" --release --min-api 30 --lib "$android_jar" \
    --output "$scratch_dir/dex" "$scratch_dir/classes.jar"

zip -q -j "$scratch_dir/unsigned.apk" "$scratch_dir/dex/"*.dex
"$build_tools/zipalign" -P 16 4 "$scratch_dir/unsigned.apk" "$scratch_dir/aligned.apk"

keystore="$build_dir/verrou-pixel-debug.p12"
if [[ ! -f "$keystore" ]]; then
    keytool -genkeypair -noprompt -storetype PKCS12 \
        -keystore "$scratch_dir/verrou-pixel-debug.p12" -storepass android -keypass android \
        -alias verrou-pixel-debug -keyalg RSA -keysize 2048 -validity 10000 \
        -dname 'CN=Verrou Pixel Debug'
    if ! ln "$scratch_dir/verrou-pixel-debug.p12" "$keystore" 2>/dev/null && [[ ! -f "$keystore" ]]; then
        printf 'Impossible de créer la clé de signature dans %s\n' "$build_dir" >&2
        exit 1
    fi
fi

"$build_tools/apksigner" sign --ks "$keystore" --ks-key-alias verrou-pixel-debug \
    --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false \
    --out "$scratch_dir/verrou-pixel.apk" "$scratch_dir/aligned.apk"
"$build_tools/zipalign" -c -P 16 4 "$scratch_dir/verrou-pixel.apk"
"$build_tools/apksigner" verify "$scratch_dir/verrou-pixel.apk"

mv -f -- "$scratch_dir/verrou-pixel.apk" "$build_dir/verrou-pixel.apk"
printf '%s\n' "$build_dir/verrou-pixel.apk"
