#!/usr/bin/env bash
set -euo pipefail

output_apk="${DIPLAY_OUTPUT_APK:-carloplay-hs5.apk}"
if [[ "$output_apk" == */* ]]; then
  echo "DIPLAY_OUTPUT_APK must be a filename in the project directory." >&2
  exit 2
fi

image="diplay-android-dev:36-amd64"
source_only="${DIPLAY_SOURCE_ONLY:-0}"
auth_dir="${DIPLAY_AUTH_ASSETS_DIR:-}"
prepared_auth_dir="${DIPLAY_PREPARED_AUTH_ASSETS_DIR:-}"
debug_keystore="${CARLOCAR_DEBUG_KEYSTORE_PATH:-$PWD/.private/carlocar-debug.jks}"

if [[ "$source_only" != "1" ]]; then
  if [[ -n "$auth_dir" && -n "$prepared_auth_dir" ]]; then
    echo "Set only one of DIPLAY_AUTH_ASSETS_DIR or DIPLAY_PREPARED_AUTH_ASSETS_DIR." >&2
    exit 2
  fi
  if [[ -z "$auth_dir" && -z "$prepared_auth_dir" ]]; then
    cat >&2 <<'EOF'
Missing authentication assets.

For a standalone CarPlay APK, point it at a private directory containing:
  offline-mfi/identity.pk8
  offline-mfi/certificate.p7b

For an incremental rebuild signed with the same key, use
DIPLAY_PREPARED_AUTH_ASSETS_DIR with:
  offline-mfi/identity.p8e
  offline-mfi/certificate.p7b

Use DIPLAY_SOURCE_ONLY=1 only for UI/ABI tests; that APK cannot authenticate CarPlay.
EOF
    exit 2
  fi
  if [[ -n "$auth_dir" ]]; then
    auth_dir="$(cd "$auth_dir" && pwd -P)"
    for file in offline-mfi/identity.pk8 offline-mfi/certificate.p7b; do
      if [[ ! -s "$auth_dir/$file" ]]; then
        echo "Missing or empty authentication file: $auth_dir/$file" >&2
        exit 2
      fi
    done
  else
    prepared_auth_dir="$(cd "$prepared_auth_dir" && pwd -P)"
    for file in offline-mfi/identity.p8e offline-mfi/certificate.p7b; do
      if [[ ! -s "$prepared_auth_dir/$file" ]]; then
        echo "Missing or empty protected authentication file: $prepared_auth_dir/$file" >&2
        exit 2
      fi
    done
  fi
fi

if [[ "${DIPLAY_RUN_ALL_TESTS:-0}" == "1" ]]; then
  test_args=(:shared:testDebugUnitTest)
else
  # Keep the reproducible HS5 build independent of host-only ADB/VPN tests. Run the new input
  # mapping test here; set DIPLAY_RUN_ALL_TESTS=1 when a full Android test environment is present.
  test_args=(
    :shared:testDebugUnitTest
    --tests com.shilapi.xcertplay.airplay.CarPlayTelephonyButtonTest
  )
fi

docker build --platform linux/amd64 --file Dockerfile.android --tag "$image" .

docker_args=(
  run --rm
  --platform linux/amd64
  --volume "$PWD:/workspace"
  --volume diplay-gradle-cache-amd64:/gradle-cache
  --workdir /workspace
)
if [[ -s "$debug_keystore" ]]; then
  debug_keystore="$(cd "$(dirname "$debug_keystore")" && pwd -P)/$(basename "$debug_keystore")"
  docker_args+=(
    --env CARLOCAR_DEBUG_KEYSTORE_PATH=/carlocar-signing/carlocar-debug.jks
    --volume "$debug_keystore:/carlocar-signing/carlocar-debug.jks:ro"
  )
fi
build_task=:mobile:assembleDebug
gradle_args=(-Pdiplay.androidApi=36)
if [[ "$source_only" != "1" ]]; then
  docker_args+=(
    --env CARLOCAR_OPTIMIZE=true
    --env CARLOCAR_SIGNER_CERT_SHA256="${CARLOCAR_SIGNER_CERT_SHA256:-e43b7d539215734573e6f6a7868a4369141a4f08ce9f9a3e6f5a9ebc68b4acc9}"
  )
  if [[ -n "$auth_dir" ]]; then
    docker_args+=(
      --env DIPLAY_AUTH_ASSETS_DIR=/auth-assets
      --volume "$auth_dir:/auth-assets:ro"
    )
  else
    docker_args+=(
      --env DIPLAY_PREPARED_AUTH_ASSETS_DIR=/prepared-auth-assets
      --volume "$prepared_auth_dir:/prepared-auth-assets:ro"
    )
  fi
  build_task=:mobile:assembleStandaloneDebug
fi

docker "${docker_args[@]}" "$image" \
  ./gradlew --no-configuration-cache "${gradle_args[@]}" "${test_args[@]}" "$build_task" --stacktrace

cp mobile/build/outputs/apk/debug/mobile-debug.apk "$output_apk"
if [[ "$source_only" == "1" ]]; then
  echo "Built source-only $PWD/$output_apk (CarPlay authentication unavailable)"
else
  echo "Built standalone $PWD/$output_apk"
fi
