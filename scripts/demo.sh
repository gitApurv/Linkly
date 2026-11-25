#!/usr/bin/env bash
# ==============================================================================
# Linkly Interactive Live Demo (Bash)
# ==============================================================================

set -euo pipefail
BASE_URL="http://localhost:8080"

echo "=================================================================="
echo "🚀 Starting Linkly Interactive Live Demonstration"
echo "=================================================================="

# 1. Healthcheck
echo -e "\n[1/6] Checking Application & Infrastructure Health..."
if curl -sf "$BASE_URL/actuator/health" > /dev/null; then
  echo "  ✅ Linkly Status: UP"
else
  echo "  ❌ Linkly is not running at $BASE_URL. Run: mvn spring-boot:run"
  exit 1
fi

# 2. Create Short Link
echo -e "\n[2/6] Creating Short Link with Custom Alias..."
TIMESTAMP=$(date +%s)
SLUG="demo-${TIMESTAMP}"
CREATE_RES=$(curl -s -X POST "$BASE_URL/api/v1/links" \
  -H "Content-Type: application/json" \
  -d "{\"originalUrl\": \"https://github.com/linkly?demo=${TIMESTAMP}\", \"customAlias\": \"${SLUG}\"}")
echo "  ✅ Response: ${CREATE_RES}"

# 3. Perform Redirections
echo -e "\n[3/6] Executing Fast Non-Blocking HTTP 307 Redirects..."
for i in {1..3}; do
  STATUS=$(curl -s -o /dev/null -w "%{http_code}" -H "X-Forwarded-For: 10.0.0.${i}" "$BASE_URL/${SLUG}")
  echo "  ✅ Redirect #${i}: HTTP ${STATUS}"
done

# 4. Demonstrate Atomic maxClicks Quota Enforcement
echo -e "\n[4/6] Testing Strict Atomic Quotas (maxClicks = 3)..."
CAPPED_SLUG="capped-${TIMESTAMP}"
curl -s -X POST "$BASE_URL/api/v1/links" \
  -H "Content-Type: application/json" \
  -d "{\"originalUrl\": \"https://example.com/flash-sale\", \"customAlias\": \"${CAPPED_SLUG}\", \"maxClicks\": 3}" > /dev/null

for i in {1..4}; do
  CODE=$(curl -s -o /dev/null -w "%{http_code}" "$BASE_URL/${CAPPED_SLUG}")
  if [ "$CODE" == "307" ]; then
    echo "  Request #${i}: HTTP 307 (Allowed)"
  elif [ "$CODE" == "410" ]; then
    echo "  Request #${i}: HTTP 410 Gone (Quota Capped! Zero Overselling)"
  fi
done

# 5. Query ClickHouse Analytics
echo -e "\n[5/6] Querying ClickHouse Real-Time Analytics..."
sleep 2
curl -s "$BASE_URL/api/v1/links/${SLUG}/analytics" | jq . || curl -s "$BASE_URL/api/v1/links/${SLUG}/analytics"

echo -e "\n=================================================================="
echo "🎉 Live Demonstration Completed Successfully!"
echo "=================================================================="
