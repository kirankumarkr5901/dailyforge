#!/usr/bin/env bash
# Smoke test against a running server: sign in as the demo user, then call every GET
# endpoint that takes no path id. Any 5xx fails. A 4xx is allowed (some need a query
# parameter). Usage: scripts/smoke-test.sh http://localhost:8080
set -u
BASE=${1:-http://localhost:8080}
HERE=$(cd "$(dirname "$0")" && pwd)

for i in $(seq 1 120); do
  curl -fs "$BASE/actuator/health/liveness" > /dev/null && break
  sleep 2
done
health=$(curl -s "$BASE/actuator/health")
echo "health: $health"
case "$health" in *'"status":"UP"'*) ;; *) echo "FAIL: health is not UP"; exit 1 ;; esac

token=$(curl -s -X POST "$BASE/api/v1/auth/demo" -H 'Content-Type: application/json' -d '{}' \
  | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
[ -n "$token" ] || { echo "FAIL: demo sign-in returned no token"; exit 1; }

# Every @GetMapping without a path variable, read from the source so new pages are covered.
endpoints=$(cd "$HERE/../src/main/java" && for f in $(grep -rl "@RestController" .); do
  base=$(grep -o '@RequestMapping("[^"]*")' "$f" | head -1 | sed 's/@RequestMapping("\(.*\)")/\1/')
  grep -o '@GetMapping\(("[^"]*")\)\?' "$f" | sed "s#@GetMapping(\"\(.*\)\")#$base\1#; s#@GetMapping\$#$base#"
done | grep -v "{" | sort -u)

fails=0; count=0
for e in $endpoints; do
  code=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $token" "$BASE$e")
  count=$((count + 1))
  if [ "$code" -ge 500 ] || [ "$code" = "000" ]; then echo "FAIL $code $e"; fails=$((fails + 1)); fi
done
echo "$count endpoints called, $fails server errors"
[ "$fails" -eq 0 ]
