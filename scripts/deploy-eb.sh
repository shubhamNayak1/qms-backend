#!/usr/bin/env bash
# Deploy the backend to Elastic Beanstalk from a prebuilt jar.
#
#   scripts/deploy-eb.sh [git-ref]        default ref: origin/main
#   DRY_RUN=1 scripts/deploy-eb.sh        build the bundle only, deploy nothing
#
# Builds the jar in a throw-away checkout of <git-ref> (your working copy and
# a locally running target/*.jar are never touched), packages Dockerfile +
# app.jar + .ebextensions + .platform, uploads it, deploys it and waits until the
# environment is Ready and /actuator/health is UP.
#
# Settings (environment variables): EB_APP (qms-backend), EB_ENV
# (qms-backend-prod), AWS_REGION (ap-south-1), EB_BUCKET (default: the
# account's Elastic Beanstalk bucket, looked up with create-storage-location).
set -euo pipefail

REF="${1:-origin/main}"
EB_APP="${EB_APP:-qms-backend}"
EB_ENV="${EB_ENV:-qms-backend-prod}"
AWS_REGION="${AWS_REGION:-ap-south-1}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d)"
cleanup() { git -C "$ROOT" worktree remove --force "$WORK/src" >/dev/null 2>&1 || true; rm -rf "$WORK"; }
trap cleanup EXIT

git -C "$ROOT" fetch -q origin
SHA="$(git -C "$ROOT" rev-parse --short "$REF")"
LABEL="${EB_APP}-${SHA}-prebuilt"
echo "▸ Building $REF ($SHA) in a clean checkout"
git -C "$ROOT" worktree add -q --detach "$WORK/src" "$REF"
(cd "$WORK/src" && mvn -q package -DskipTests)

echo "▸ Packaging $LABEL.zip"
mkdir "$WORK/bundle"
cp "$WORK/src/target/qms-backend-1.0.0.jar" "$WORK/bundle/app.jar"
cp "$WORK/src/Dockerfile" "$WORK/bundle/"
cp -R "$WORK/src/.ebextensions" "$WORK/src/.platform" "$WORK/bundle/"
(cd "$WORK/bundle" && zip -qr "$WORK/$LABEL.zip" Dockerfile app.jar .ebextensions .platform)
ls -lh "$WORK/$LABEL.zip" | awk '{print "  size " $5}'

if [ "${DRY_RUN:-0}" = "1" ]; then
  mkdir -p "$ROOT/target" && cp "$WORK/$LABEL.zip" "$ROOT/target/"
  echo "DRY_RUN: bundle saved to target/$LABEL.zip; nothing deployed."
  exit 0
fi

EB_BUCKET="${EB_BUCKET:-$(aws elasticbeanstalk create-storage-location --region "$AWS_REGION" --query S3Bucket --output text)}"
KEY="$EB_APP/$LABEL.zip"
echo "▸ Uploading to s3://$EB_BUCKET/$KEY"
aws s3 cp --region "$AWS_REGION" --only-show-errors "$WORK/$LABEL.zip" "s3://$EB_BUCKET/$KEY"
if ! aws elasticbeanstalk describe-application-versions --region "$AWS_REGION" --application-name "$EB_APP" \
      --version-labels "$LABEL" --query 'ApplicationVersions[0].VersionLabel' --output text | grep -q "$LABEL"; then
  aws elasticbeanstalk create-application-version --region "$AWS_REGION" --application-name "$EB_APP" \
    --version-label "$LABEL" --source-bundle "S3Bucket=$EB_BUCKET,S3Key=$KEY" >/dev/null
fi

echo "▸ Deploying $LABEL to $EB_ENV"
aws elasticbeanstalk update-environment --region "$AWS_REGION" --environment-name "$EB_ENV" \
  --version-label "$LABEL" >/dev/null
for _ in $(seq 1 60); do
  read -r STATUS HEALTH VERSION < <(aws elasticbeanstalk describe-environments --region "$AWS_REGION" \
    --environment-names "$EB_ENV" --query 'Environments[0].[Status,Health,VersionLabel]' --output text)
  [ "$STATUS" = "Ready" ] && break
  sleep 10
done
echo "  environment: $STATUS / $HEALTH / $VERSION"
[ "$VERSION" = "$LABEL" ] || { echo "Deploy did not take: environment runs $VERSION. Check: aws elasticbeanstalk describe-events --environment-name $EB_ENV" >&2; exit 1; }

URL="http://$(aws elasticbeanstalk describe-environments --region "$AWS_REGION" --environment-names "$EB_ENV" \
  --query 'Environments[0].CNAME' --output text)/actuator/health"
for _ in $(seq 1 30); do
  if curl -fsS -m 5 "$URL" | grep -q '"UP"'; then echo "✓ $LABEL is live and healthy"; exit 0; fi
  sleep 10
done
echo "Deployed, but $URL is not UP yet." >&2; exit 1
