#!/usr/bin/env bash
# OUTDATED: old Google Cloud Run deploy (needs billing). Use Render free instead: docs/RENDER_FREE_SETUP_HI.md
# Astra AI backend -> Cloud Run (free-tier friendly). Run from Google Cloud Shell:
#   cd deploy && GCP_PROJECT_ID=your-project-id GEMINI_API_KEY=your-key ./deploy_gcp.sh
set -euo pipefail

PROJECT_ID="${GCP_PROJECT_ID:?Set GCP_PROJECT_ID first}"
# us-central1 = Tier-1 (cheapest) region; Cloud Storage "always free" also only in us-central1/us-east1/us-west1.
REGION="${GCP_REGION:-us-central1}"
SERVICE_NAME="astra-backend"
BUCKET_NAME="${PROJECT_ID}-astra-artifacts"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"

gcloud config set project "$PROJECT_ID"

gcloud services enable \
  run.googleapis.com \
  firestore.googleapis.com \
  secretmanager.googleapis.com \
  cloudtasks.googleapis.com \
  storage.googleapis.com \
  cloudbuild.googleapis.com \
  artifactregistry.googleapis.com

# Firestore (default) database in Native mode (free quota applies only to the (default) DB)
gcloud firestore databases create --location="$REGION" --type=firestore-native 2>/dev/null || echo "Firestore DB already exists"

gcloud storage buckets create "gs://${BUCKET_NAME}" --location="$REGION" --uniform-bucket-level-access 2>/dev/null || echo "Bucket already exists"

gcloud tasks queues create astra-task-queue --location="$REGION" 2>/dev/null || echo "Queue already exists"

# Secrets: create + add a version (Gemini key from env, OTP key auto-generated if missing)
gcloud secrets create GEMINI_API_KEY --replication-policy="automatic" 2>/dev/null || true
gcloud secrets create OTP_ENCRYPTION_KEY --replication-policy="automatic" 2>/dev/null || true

if [ -n "${GEMINI_API_KEY:-}" ]; then
  printf '%s' "$GEMINI_API_KEY" | gcloud secrets versions add GEMINI_API_KEY --data-file=-
elif ! gcloud secrets versions list GEMINI_API_KEY --filter="state=ENABLED" --format="value(name)" | grep -q .; then
  echo "ERROR: GEMINI_API_KEY secret has no value. Re-run with GEMINI_API_KEY=your-key ./deploy_gcp.sh" >&2
  exit 1
fi

if ! gcloud secrets versions list OTP_ENCRYPTION_KEY --filter="state=ENABLED" --format="value(name)" | grep -q .; then
  python3 -c "import base64,os;print(base64.urlsafe_b64encode(os.urandom(32)).decode(),end='')" \
    | gcloud secrets versions add OTP_ENCRYPTION_KEY --data-file=-
fi

# Cloud Run default runtime service account needs to read secrets + use Firestore/Storage
PROJECT_NUMBER="$(gcloud projects describe "$PROJECT_ID" --format='value(projectNumber)')"
RUNTIME_SA="${PROJECT_NUMBER}-compute@developer.gserviceaccount.com"
for ROLE in roles/secretmanager.secretAccessor roles/datastore.user roles/storage.objectAdmin roles/cloudtasks.enqueuer; do
  gcloud projects add-iam-policy-binding "$PROJECT_ID" \
    --member="serviceAccount:${RUNTIME_SA}" --role="$ROLE" --condition=None --quiet >/dev/null
done

# min-instances 0 => no cost when idle. max-instances kept low to stay near free limits.
gcloud run deploy "$SERVICE_NAME" \
  --source "${SCRIPT_DIR}/../backend" \
  --region "$REGION" \
  --platform managed \
  --allow-unauthenticated \
  --memory 2Gi \
  --cpu 1 \
  --timeout 600 \
  --min-instances 0 \
  --max-instances 2 \
  --set-env-vars "ENVIRONMENT=production,GCP_PROJECT_ID=${PROJECT_ID},GCP_REGION=${REGION},GCS_BUCKET_NAME=${BUCKET_NAME}"

URL="$(gcloud run services describe "$SERVICE_NAME" --region "$REGION" --format='value(status.url)')"
echo ""
echo "Backend URL: ${URL}"
echo "Health check: curl ${URL}/health"
echo "Next: GitHub repo -> Settings -> Secrets and variables -> Actions -> Variables -> ASTRA_BACKEND_URL = ${URL}"
