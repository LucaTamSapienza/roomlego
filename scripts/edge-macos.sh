#!/bin/bash
set -euo pipefail

watch_usb() {
    local adb=adb serial="" devices candidate packages mappings target
    local port=tcp:18443 warning=""
    if ! command -v adb >/dev/null; then
        adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
        if [[ ! -x $adb ]]; then
            echo "ADB non disponibile." >&2
            exit 1
        fi
    fi

    echo "Attendo un solo telefono USB autorizzato con RoomLego. Ctrl+C per uscire."
    while true; do
        if ! devices=$("$adb" devices -l 2>/dev/null); then
            sleep 1
            continue
        fi
        candidate=$(awk -v selected="$serial" '
            /[[:space:]]usb:/ && $1 !~ /^emulator-/ {
                count++
                if ($2 == "device" && (selected == "" || $1 == selected)) found = $1
            }
            END { if (selected != "" || count == 1) print found }
        ' <<< "$devices")
        if [[ -z $candidate ]]; then
            warning=""
            sleep 1
            continue
        fi
        if [[ -z $serial ]]; then
            if ! packages=$("$adb" -s "$candidate" shell pm path it.roomlego 2>/dev/null) ||
                [[ $packages != package:* ]]; then
                sleep 1
                continue
            fi
            serial=$candidate
            echo "Telefono RoomLego selezionato. Ripristino automatico della porta 18443 attivo."
        fi

        if mappings=$("$adb" -s "$serial" reverse --list 2>/dev/null); then
            target=$(awk -v port="$port" 'NF >= 2 && $(NF-1) == port { print $NF; exit }' <<< "$mappings")
            if [[ -z $target ]]; then
                if "$adb" -s "$serial" reverse --no-rebind "$port" "$port" >/dev/null 2>&1; then
                    echo "Inoltro USB 18443 attivo."
                    warning=""
                elif [[ $warning != failed ]]; then
                    echo "Inoltro USB 18443 non riuscito. Riprovo." >&2
                    warning=failed
                fi
            elif [[ $target == "$port" ]]; then
                warning=""
            elif [[ $warning != occupied ]]; then
                echo "Porta USB 18443 già inoltrata a un'altra destinazione. Lascio l'inoltro esistente." >&2
                warning=occupied
            fi
        fi
        sleep 1
    done
}

if [[ ${1:-} == watch-usb ]]; then
    watch_usb
    exit 0
fi

valid_wifi_host() {
    local octet='(0|[1-9][0-9]{0,2})'
    local pattern="^$octet\\.$octet\\.$octet\\.$octet$"
    [[ $1 =~ $pattern ]] || return 1
    local first=${BASH_REMATCH[1]} second=${BASH_REMATCH[2]}
    (( second <= 255 && BASH_REMATCH[3] <= 255 && BASH_REMATCH[4] <= 255 &&
        (first == 10 || (first == 172 && second >= 16 && second <= 31) ||
        (first == 192 && second == 168)) ))
}

host=127.0.0.1
suffix=""
if [[ -n ${ROOMLEGO_WIFI_HOST:-} ]]; then
    if ! valid_wifi_host "$ROOMLEGO_WIFI_HOST"; then
        echo "ROOMLEGO_WIFI_HOST deve essere un indirizzo IPv4 privato RFC 1918." >&2
        exit 1
    fi
    host=$ROOMLEGO_WIFI_HOST
    suffix=-wifi
fi

: "${ROOMLEGO_TF_DIR:?Indica la directory Terraform configurata}"
: "${FIREBASE_PROJECT_ID:?Indica il progetto Firebase}"
if [[ ! $FIREBASE_PROJECT_ID =~ ^[a-z][a-z0-9-]*$ ]]; then
    echo "Progetto Firebase non valido." >&2
    exit 1
fi

edge_dir="$HOME/Library/Application Support/RoomLego/edge/$FIREBASE_PROJECT_ID"
api_url=$(terraform -chdir="$ROOMLEGO_TF_DIR" output -raw api_url)
service_account=$(terraform -chdir="$ROOMLEGO_TF_DIR" output -raw edge_service_account)
if [[ $api_url != https://?* || -z $service_account ]]; then
    echo "Verifica gli output api_url e edge_service_account di Terraform." >&2
    exit 1
fi

cd "$(dirname "$0")/../edge-cloud/vision"
unset ROOMLEGO_DEMO GOOGLE_APPLICATION_CREDENTIALS
# Prefer project-local Application Default Credentials when configured.
# Retain a caller's explicit SDK location and the standard fallback.
project_sdk="$HOME/Library/Application Support/RoomLego/gcp/$FIREBASE_PROJECT_ID/sdk"
if [[ -n ${ROOMLEGO_GCLOUD_ACCOUNT:-} ]]; then
    command -v gcloud >/dev/null || { echo "Per l’account selezionato serve gcloud." >&2; exit 1; }
elif [[ -z ${CLOUDSDK_CONFIG:-} && -f "$project_sdk/application_default_credentials.json" ]]; then
    export CLOUDSDK_CONFIG="$project_sdk"
    export GOOGLE_CLOUD_QUOTA_PROJECT="$FIREBASE_PROJECT_ID"
fi
export FIREBASE_PROJECT_ID DEPLOY_MODE=edge VISION_BACKEND=yolo ROOMLEGO_BENCHMARK=1
export CLOUD_API_URL="$api_url" EDGE_SERVICE_ACCOUNT="$service_account"
export OUTBOX_PATH="$edge_dir/outbox$suffix.db"
runner=.venv-yolo/bin/python
if [[ ${ROOMLEGO_QUALITY:-0} == 1 ]]; then
    runner=.venv-quality/bin/python
fi
exec "$runner" -m uvicorn app:app \
    --host "$host" --port 18443 --workers 1 --no-access-log \
    --ssl-certfile "$edge_dir/edge$suffix.crt" --ssl-keyfile "$edge_dir/edge$suffix.key"
