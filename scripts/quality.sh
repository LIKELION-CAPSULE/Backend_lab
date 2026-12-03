#!/usr/bin/env bash
# 메이트 품질 테스트를 실제 키로 돌린다 (ADR 0048). 파이프라인 버전(PipelineVersion.CURRENT)을 올린 PR 전에 한 번.
#   scripts/quality.sh                 # 채린 · 서도현 둘 다
#   scripts/quality.sh chaerin         # 하나만 (characters/<code>)
#   scripts/quality.sh --keep ...      # 끝나도 임시 DB · 서버를 남김 (실험실에서 대화록을 볼 때)
#   REPEATS=3 scripts/quality.sh       # 대본마다 n번 (흔들림을 볼 때. 기본 1)
#   QUALITY_DIR=v5-m scripts/quality.sh  # 결과 폴더 이름 (기본 = 파이프라인 버전). 측정 방식만 바뀐 재측정을 옛 결과와 따로 둘 때
# 하는 일: 임시 DB 생성 → 이 worktree 서버(local 프로필, 실험실 켜짐) → 메이트마다 quality 실행(심사 포함) → 결과를
#   docs/pipeline/quality/<버전>/<code>.json · .md 로 저장하고 이전 버전과 항목별 비교 표 → 서버 · DB 정리
# 실제 키는 run-local.sh처럼 .env.local에서 환경변수로만 넘긴다 (값은 출력하지 않음). 기본 공급자는 anthropic(운영과 같게),
#   .env.local의 provider/fallback은 쓰지 않는다 (대체 = 기본이면 앱이 안 뜸, ADR 0044)
# 비용: 메이트당 약 $0.9 (답장 · 반응 Sonnet(#337부터 반응도) · 심사 Opus), 두 메이트 동시 약 10분.
#   두 메이트를 같이 돌리면 Anthropic 응답 시간 초과가 났다(ADR 0054): `scripts/quality.sh chaerin` · `scripts/quality.sh dohyun` 하나씩이 안전
# 표의 '베낌'은 대화 예시의 메이트 말과 공백 · 문장부호를 뺀 10글자가 이어지는 답의 비율 (ADR 0055), 베낀 답은 .md 맨 끝에
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

KEEP=0
CODES=()
for a in "$@"; do
  case "$a" in
    --keep) KEEP=1 ;;
    -h|--help) sed -n '2,14p' "$0"; exit 0 ;;
    *) CODES+=("$a") ;;
  esac
done
[ ${#CODES[@]} -eq 0 ] && CODES=(chaerin dohyun)
REPEATS="${REPEATS:-1}"

VERSION="$(grep -oE 'CURRENT = "[^"]+"' src/main/java/com/capsule/dialogue/service/PipelineVersion.java | sed 's/.*"\(.*\)"/\1/')"
[ -n "$VERSION" ] || { echo "PipelineVersion.CURRENT를 못 읽음" >&2; exit 1; }
VERSION="${QUALITY_DIR:-$VERSION}"
OUT="docs/pipeline/quality/$VERSION"
mkdir -p "$OUT"

slug="$(basename "$PWD" | tr '[:upper:]' '[:lower:]' | tr -c 'a-z0-9\n' '_' | cut -c1-30)"
DB_NAME="capsule_quality_${slug}"
PORT=$(( 8180 + $(printf '%s' "$PWD" | cksum | cut -d' ' -f1) % 100 ))
BASE="http://127.0.0.1:$PORT"

# --- 실제 키: .env.local(이 worktree 또는 원래 레포)에서 정해 둔 이름만 ---
ENV_LOCAL=.env.local
[ -f "$ENV_LOCAL" ] || ENV_LOCAL="$(cd "$(git rev-parse --git-common-dir)/.." && pwd)/.env.local"
load_env_local() {
  [ -f "$ENV_LOCAL" ] || return 0
  while IFS= read -r line; do
    key="${line%%=*}"; value="${line#*=}"
    if [ -z "${!key:-}" ]; then export "$key=$value"; fi
  done < <(tr -d '\r' < "$ENV_LOCAL" | grep -E "^($1)=" || true)
}
load_env_local 'ANTHROPIC_API_KEY|OPENAI_API_KEY|JEV_API_KEY|CAPSULE_LLM_DECIDE_PROVIDER'
[ -n "${ANTHROPIC_API_KEY:-}" ] || { echo "ANTHROPIC_API_KEY가 없음 (.env.local)" >&2; exit 1; }
export CAPSULE_LLM_PROVIDER="${CAPSULE_QUALITY_PROVIDER:-anthropic}"
export CAPSULE_LLM_FALLBACK_PROVIDER=
export CAPSULE_TTS_PROVIDER=fake

# --- 임시 DB (로컬 Docker postgres) ---
PG="$(docker ps --filter name=postgres --format '{{.Names}}' | head -1)"
[ -n "$PG" ] || { echo "로컬 postgres 컨테이너가 없음 (scripts/run-local.sh로 한 번 띄워 둘 것)" >&2; exit 1; }
docker exec "$PG" psql -U capsule -d postgres -tc "SELECT 1 FROM pg_database WHERE datname='$DB_NAME'" | grep -q 1 \
  || docker exec "$PG" psql -U capsule -d postgres -c "CREATE DATABASE $DB_NAME" >/dev/null

# --- 서버 ---
LOG="build/quality-server.log"; mkdir -p build
GRADLEW=./gradlew; [ -f gradlew.bat ] && [ "${OS:-}" = "Windows_NT" ] && GRADLEW=./gradlew.bat
SPRING_PROFILES_ACTIVE=local SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5432/$DB_NAME" \
  SPRING_DATA_REDIS_PORT="${CAPSULE_LOCAL_REDIS_PORT:-6380}" SERVER_PORT="$PORT" \
  "$GRADLEW" bootRun --console=plain -q > "$LOG" 2>&1 &
GRADLE_PID=$!

server_pid() {
  if [ "${OS:-}" = "Windows_NT" ]; then netstat -ano | grep -E ":$PORT +.*LISTENING" | awk '{print $NF}' | head -1
  else lsof -ti ":$PORT" 2>/dev/null | head -1; fi
}
stop_server() {
  local pid; pid="$(server_pid || true)"
  if [ -n "$pid" ]; then
    if [ "${OS:-}" = "Windows_NT" ]; then taskkill //PID "$pid" //F >/dev/null 2>&1 || true; else kill "$pid" 2>/dev/null || true; fi
  fi
  kill "$GRADLE_PID" 2>/dev/null || true
}
cleanup() {
  if [ "$KEEP" = 1 ]; then echo "--keep: 서버 $BASE · DB $DB_NAME 그대로 둠 (실험실 $BASE/internal/llm-lab)"; return; fi
  stop_server
  docker exec "$PG" psql -U capsule -d postgres -c "DROP DATABASE IF EXISTS $DB_NAME" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "▶ 파이프라인 $VERSION · 서버 $BASE · DB $DB_NAME · 공급자 $CAPSULE_LLM_PROVIDER (로그 $LOG)"
for i in $(seq 1 120); do
  if grep -qE "APPLICATION FAILED|BUILD FAILED" "$LOG"; then echo "서버가 못 떴음. $LOG 확인" >&2; exit 1; fi
  curl -sf -o /dev/null "$BASE/internal/llm-lab/api/characters/1/content" && break
  sleep 3
done
curl -sf -o /dev/null "$BASE/internal/llm-lab/api/characters/1/content" || { echo "서버 준비 시간 초과. $LOG 확인" >&2; exit 1; }

# --- 메이트 id: 실험실 설정 출처(code)로 id 1~20을 훑는다 (로그인 메이트 목록(/api/login-mates)은 coming_soon 메이트가 빠진다) ---
declare -A RUN
for code in "${CODES[@]}"; do
  id=""
  for i in $(seq 1 20); do
    found="$(curl -sf "$BASE/internal/llm-lab/api/characters/$i/content/source" | python3 -c "import json,sys; print(json.load(sys.stdin)['code'])" 2>/dev/null || true)"
    if [ "$found" = "$code" ]; then id="$i"; break; fi
  done
  [ -n "$id" ] || { echo "캐릭터 id 1~20에 설정 code '$code'가 없음 (characters 행 · profile.yml characterName 확인)" >&2; exit 1; }
  run_id="$(curl -sf -X POST "$BASE/internal/llm-lab/api/characters/$id/quality?repeats=$REPEATS&judge=true" \
    -H 'Content-Type: application/json' -d "{\"provider\":\"$CAPSULE_LLM_PROVIDER\"}" | python3 -c "import json,sys; print(json.load(sys.stdin)['id'])")"
  RUN[$code]="$run_id"
  echo "  $code(id $id) → 품질 실행 $run_id"
done

# --- 끝날 때까지 (10초마다) ---
for i in $(seq 1 180); do
  running=0
  for code in "${CODES[@]}"; do
    st="$(curl -sf "$BASE/internal/llm-lab/api/quality/${RUN[$code]}" | python3 -c "import json,sys; d=json.load(sys.stdin); print(d['status'], d['done'], d['expected'])")"
    case "$st" in RUNNING*) running=1 ;; esac
  done
  [ "$running" = 0 ] && break
  sleep 10
done

# --- 저장 · 비교 ---
for code in "${CODES[@]}"; do
  curl -sf "$BASE/internal/llm-lab/api/quality/${RUN[$code]}" > "$OUT/$code.json"
done
PYTHONIOENCODING=utf-8 python3 - "$VERSION" "$OUT" "${CODES[@]}" <<'EOF'
import json, os, re, sys
version, out, codes = sys.argv[1], sys.argv[2], sys.argv[3:]
root = os.path.dirname(out)
def vnum(v):
    m = re.match(r"v(\d+)", v); return int(m.group(1)) if m else -1
# 같은 번호면 이름순 (v5 < v5-m: 재측정이 뒤)
previous = sorted((d for d in os.listdir(root) if os.path.isdir(os.path.join(root, d)) and d != version and vnum(d) >= 0), key=lambda d: (vnum(d), d))
prev = previous[-1] if previous else None
for code in codes:
    d = json.load(open(f"{out}/{code}.json", encoding="utf-8"))
    base = None
    if prev and os.path.exists(f"{root}/{prev}/{code}.json"):
        base = json.load(open(f"{root}/{prev}/{code}.json", encoding="utf-8"))
    lines = [f"# 품질 {code} · 파이프라인 {version} (실행 {d['runId']}, {d['status']} {d['done']}/{d['expected']}, 통과 {d['pass']})", ""]
    # null 점수(먼저 건 말이 없는 대본의 흐름 · 심사 못 받음)는 "–" (ADR 0054)
    num = lambda v, f=".1f": "–" if v is None else format(v, f)
    lines.append("| 항목 | " + (f"{prev} | " if base else "") + f"{version} |")
    lines.append("|---|" + ("---|" if base else "") + "---|")
    for k, v in d.get("judgeItems", {}).items():
        b = base.get("judgeItems", {}).get(k) if base else None
        lines.append(f"| {k} | " + (f"{num(b)} | " if base else "") + f"{num(v)} |")
    # 예시 베낌 (ADR 0055): 대화 예시의 메이트 말과 공백 · 문장부호를 뺀 10글자가 이어지는 답의 비율. 옛 결과엔 없다
    pct = lambda v: "–" if v is None else f"{v*100:.0f}%"
    lines.append("| 예시 베낌 | " + (f"{pct(base.get('exampleCopy'))} | " if base else "") + f"{pct(d.get('exampleCopy'))} |")
    lines += ["", "| 대본 | 턴 | 반응 | 질문 끝 | 베낌 | 심사 | 흐름 | 실패 |", "|---|---|---|---|---|---|---|---|"]
    for r in d.get("rows", []):
        flow = (r.get("judgeScores") or {}).get("흐름")
        copied = len(r.get("copied") or [])
        lines.append(f"| {r['name'].replace('품질 ', '')} | {r['turns']} | {r['reactions']} | {r['questionEnd']*100:.0f}% | "
                     f"{copied / max(1, r['turns'])*100:.0f}% | {num(r.get('judge'))} | {num(flow, '.0f')} | {' / '.join(r['fails'])} |")
    copies = [(r['name'].replace('품질 ', ''), s) for r in d.get("rows", []) for s in (r.get("copied") or [])]
    if copies:
        lines += ["", "예시를 베낀 답:"] + [f"- {n}: {s}" for n, s in copies]
    open(f"{out}/{code}.md", "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print("\n".join(lines[:5 + len(d.get('judgeItems', {}))]))
    print(f"→ {out}/{code}.md · {out}/{code}.json")
EOF
echo "끝. docs/pipeline/CHANGELOG.md 표에 점수를 적고 결과 파일을 PR에 넣는다 (ADR 0048)"
