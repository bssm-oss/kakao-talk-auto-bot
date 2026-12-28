#!/usr/bin/env bash
# 헤드리스 에뮬레이터 e2e: 가짜 카카오톡 알림(답장 버튼 포함) → 수집 → 답장 결정 → RemoteInput 으로 답장 전송까지.
#
# 준비: debug APK(가짜 알림·답장 수신기는 src/debug 에만 있다), adb 로 연결된 에뮬레이터 1대.
#   emulator -avd <AVD> -no-window -no-audio -no-boot-anim &
#   ./gradlew assembleDebug
#   scripts/e2e-emulator.sh                # 기본 시나리오(네트워크 없음)
#   scripts/e2e-emulator.sh --only E3      # 시나리오 하나만
#   NVIDIA_API_KEY=... scripts/e2e-emulator.sh # 원격 시나리오(H1~H4)까지. NVIDIA_MODEL 로 모델 변경. 키가 없고 HIVE_API_KEY 가 있으면 Hive 로 돈다.
#                                              # 키는 에뮬레이터 앱 저장소에만 쓰고 출력하지 않는다.
#
# 결과: 시나리오마다 PASS/FAIL 한 줄, 마지막에 합계. 하나라도 FAIL 이면 종료 코드 1.
# 요약 파일: outputs/e2e/<시각>-summary.txt
set -uo pipefail

PKG=com.example.kakaotalkautobot
APK=${APK:-app/build/outputs/apk/debug/app-debug.apk}
ONLY=""
[ "${1:-}" = "--only" ] && ONLY="${2:-}"
OUT_DIR=outputs/e2e
mkdir -p "$OUT_DIR"
SUMMARY="$OUT_DIR/$(date +%Y%m%d-%H%M%S)-summary.txt"
PASS=0
FAIL=0
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

adbq() { adb "$@" < /dev/null; }
runas() { adbq shell "run-as $PKG sh -c '$1'"; }

app_log() { runas "cat files/logs/app.log 2>/dev/null"; }
replies() { runas "cat files/e2e/replies.log 2>/dev/null"; }
in_count() { # $1 = 방 이름 → 앱 로그의 그 방 수신(IN) 줄 수
  app_log | grep -cF "[IN] [$1] " || true
}

push_file() { # $1 = 로컬 파일, $2 = 앱 안 상대 경로
  local name
  name=$(basename "$2")
  adbq push "$1" "/data/local/tmp/e2e-$name" >/dev/null
  runas "mkdir -p \$(dirname $2) && cp /data/local/tmp/e2e-$name $2"
  adbq shell rm -f "/data/local/tmp/e2e-$name"
}

room_config() { # $1 방, $2 replyMode, $3 trigger mode, $4 trigger value, $5 canned 답장, $6 차단 발화자
  cat > "$TMP/cfg.json" <<EOF
{"name":"$1","roomPattern":"$1","enabled":true,"captureEnabled":true,"replyEnabled":true,"replyMode":"$2",
 "persona":"테스트","roomMemory":"","roomStyle":"","allowedSenders":[],"blockedSenders":[${6:+\"$6\"}],
 "cannedReplies":["$5"],"trigger":{"mode":"$3","value":"$4"},
 "provider":{"type":"llm","apiKey":"","model":"gemma-4-e2b-it-litertlm","endpoint":"","authMode":"local"}}
EOF
  push_file "$TMP/cfg.json" "files/auto_reply_configs/$1.json"
}

set_ai_enabled() { # $1 true|false
  cat > "$TMP/prefs.xml" <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="ai_reply_enabled" value="$1" />
</map>
EOF
  push_file "$TMP/prefs.xml" "shared_prefs/AppSettingsPrefs.xml"
}

post() { # $1 방, $2 발화자, $3 내용
  adbq shell am broadcast -a "$PKG.E2E_NOTIFY" -n "$PKG/.E2eNotifyReceiver" \
    --es room "'$1'" --es sender "'$2'" --es msg "'$3'" >/dev/null
}

post_kakao_group() { # $1 방, $2 발화자, $3 내용 — 방 이름이 대화 바로가기에만 있는 실제 카톡 단톡 모양
  adbq shell am broadcast -a "$PKG.E2E_NOTIFY" -n "$PKG/.E2eNotifyReceiver" \
    --es room "'$1'" --es sender "'$2'" --es msg "'$3'" --es shape kakao_group >/dev/null
}

wait_for() { # $1 설명, $2 초, $3 조건식(현재 셸에서 eval)
  local what=$1 secs=$2 cond=$3 i
  for i in $(seq 1 "$secs"); do
    if eval "$cond"; then return 0; fi
    sleep 1
  done
  echo "    시간 초과: $what" >&2
  return 1
}

TAB=$'\t'
has_log() { app_log | grep -qF -- "$1"; }
has_reply() { replies | grep -qF -- "$1$TAB$2"; }

fresh_app() {
  adbq shell am force-stop "$PKG"
  adbq shell pm clear "$PKG" >/dev/null
  adbq shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
  adbq shell cmd notification allow_listener "$PKG/$PKG.NotificationListener"
}

start_app() {
  adbq shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  wait_for "알림 리스너 연결" 15 'adbq shell dumpsys notification | grep -q "$PKG/$PKG.NotificationListener"'
  sleep 2
}

result() { # $1 이름, $2 0=통과
  if [ "$2" -eq 0 ]; then PASS=$((PASS + 1)); echo "PASS $1" | tee -a "$SUMMARY"
  else FAIL=$((FAIL + 1)); echo "FAIL $1" | tee -a "$SUMMARY"; fi
}

want() { [ -z "$ONLY" ] || [ "$ONLY" = "$1" ]; }

room_log_count() { # $1 = 방 이름 → files/room_log 의 그 방 줄 수
  local f
  for f in $(runas "ls files/room_log 2>/dev/null"); do
    if runas "head -1 files/room_log/$f" | grep -qF "\"room\":\"$1\""; then
      runas "cat files/room_log/$f" | grep -c . ; return
    fi
  done
  echo 0
}

seed_remote() { # NVIDIA_API_KEY(없으면 HIVE_API_KEY)를 앱 저장소에만 쓴다(화면·로그에 내지 않음)
  local t=hive m="${HIVE_MODEL:-deepseek-ai/deepseek-v4.1-flash-1017}" k="${HIVE_API_KEY:-}"
  if [ -n "${NVIDIA_API_KEY:-}" ]; then t=nvidia; m="${NVIDIA_MODEL:-qwen/qwen4-35b-a3b}"; k="$NVIDIA_API_KEY"; fi
  ( umask 077
    printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n    <string name="type">%s</string>\n    <string name="%s_model">%s</string>\n    <string name="%s_api_key">%s</string>\n</map>\n' \
      "$t" "$t" "$m" "$t" "$k" > "$TMP/rp.xml" )
  push_file "$TMP/rp.xml" "shared_prefs/RemoteProviderPrefs.xml"
  rm -f "$TMP/rp.xml"
}

provider_room() { # $1 방, $2 personaId
  cat > "$TMP/cfg.json" <<EOF
{"name":"$1","roomPattern":"$1","enabled":true,"captureEnabled":true,"replyEnabled":true,"replyMode":"provider",
 "persona":"테스트","personaId":"$2","roomMemory":"","roomStyle":"","allowedSenders":[],"blockedSenders":[],
 "cannedReplies":[],"trigger":{"mode":"always","value":""},
 "provider":{"type":"llm","apiKey":"","model":"gemma-4-e2b-it-litertlm","endpoint":"","authMode":"local"}}
EOF
  push_file "$TMP/cfg.json" "files/auto_reply_configs/$1.json"
}

reply_for() { replies | awk -F"$TAB" -v r="$1" '$1==r {print $2}' | tail -1; }

memory_file() { echo "files/memory/room_$(printf '%s' "$1" | shasum -a 256 | cut -c1-16).json"; }

warn() { echo "WARN $1" | tee -a "$SUMMARY"; }
skip() { echo "SKIP $1" | tee -a "$SUMMARY"; }

# ---------------------------------------------------------------- 시나리오

e1_capture_without_config() {
  fresh_app; start_app
  post "e2e-미설정방" "민수" "설정 없는 방 메시지"
  wait_for "IN 기록" 10 'has_log "[IN] [e2e-미설정방] 민수: 설정 없는 방 메시지"' &&
    wait_for "건너뜀 사유" 10 'has_log "[e2e-미설정방] 응답 설정이 없는 방입니다."' &&
    [ "$(in_count e2e-미설정방)" = "1" ] &&
    [ -z "$(replies)" ]
}

e2_ai_off_keeps_capture() {
  fresh_app
  set_ai_enabled false
  room_config "e2e-끔방" canned always "" "보내면 안 됨" ""
  start_app
  post "e2e-끔방" "민수" "꺼져 있을 때"
  wait_for "OFF 사유" 10 'has_log "[e2e-끔방] AI 답장 OFF 상태입니다."' &&
    [ "$(in_count e2e-끔방)" = "1" ] &&
    sleep 3 && [ -z "$(replies)" ]
}

e3_canned_reply_roundtrip() {
  fresh_app
  room_config "e2e-고정방" canned always "" "e2e 자동 답장" ""
  start_app
  post "e2e-고정방" "지우" "답장해줘"
  wait_for "답장 수신기에 도착" 15 'has_reply "e2e-고정방" "e2e 자동 답장"' &&
    wait_for "OUT 기록" 5 'has_log "[OUT] [e2e-고정방] e2e 자동 답장"' &&
    [ "$(in_count e2e-고정방)" = "1" ]
}

e4_keyword_trigger() {
  fresh_app
  room_config "e2e-키워드방" canned keyword "@봇" "키워드 답장" ""
  start_app
  post "e2e-키워드방" "민수" "그냥 잡담"
  sleep 4
  [ -z "$(replies)" ] || return 1
  post "e2e-키워드방" "민수" "@봇 일정 알려줘"
  wait_for "키워드 답장 도착" 15 'has_reply "e2e-키워드방" "키워드 답장"' &&
    [ "$(replies | grep -c .)" = "1" ]
}

e5_blocked_sender() {
  fresh_app
  room_config "e2e-차단방" canned always "" "차단 답장" "광고봇"
  start_app
  post "e2e-차단방" "광고봇" "광고입니다"
  sleep 5
  [ -z "$(replies)" ] && [ "$(in_count e2e-차단방)" = "1" ]
}

e6_duplicate_guard() {
  fresh_app
  room_config "e2e-중복방" canned always "" "한 번만" ""
  start_app
  post "e2e-중복방" "민수" "같은 메시지"
  post "e2e-중복방" "민수" "같은 메시지"
  wait_for "첫 답장" 15 'has_reply "e2e-중복방" "한 번만"' &&
    sleep 4 && [ "$(replies | grep -c .)" = "1" ]
}

e7_burst_keeps_order() {
  fresh_app; start_app
  local i
  for i in $(seq 1 15); do post "e2e-부하방" "수아" "순서 $i"; done
  wait_for "15건 기록" 40 '[ "$(in_count e2e-부하방)" = 15 ]' &&
    [ "$(app_log | grep -o '수아: 순서 [0-9]*' | awk '{print $3}' | tr '\n' ' ')" = "1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 " ]
}

e8_no_crash() {
  ! adbq logcat -d | grep -E "FATAL EXCEPTION" -A3 | grep -qF "$PKG"
}

e9_kakao_group_room_name() {
  fresh_app; start_app
  post_kakao_group "e2e-단톡" "김태현" "단톡 모양 알림"
  wait_for "단톡 방 이름으로 기록" 10 'has_log "[IN] [e2e-단톡] 김태현: 단톡 모양 알림"' &&
    [ "$(in_count e2e-단톡)" = "1" ]
}

f1_room_log_keeps_every_message() {
  fresh_app; start_app
  local i
  for i in 1 2 3; do post "e2e-기록방" "민수" "기록 $i"; done
  wait_for "방 기록 3줄" 20 '[ "$(room_log_count e2e-기록방)" = 3 ]'
}

h1_remote_reply_roundtrip() {
  fresh_app; seed_remote; provider_room "e2e-하이브방" "heo-dongun"; start_app
  post "e2e-하이브방" "민수" "나 오늘 발표 망했어"
  wait_for "원격 답장 도착" 60 '[ -n "$(reply_for e2e-하이브방)" ]' || return 1
  local r
  r=$(reply_for e2e-하이브방)
  echo "    답장: $r" | tee -a "$SUMMARY"
  printf '%s' "$r" | python3 -c 'import sys,re; sys.exit(0 if re.search("[\uac00-\ud7a3]", sys.stdin.read()) else 1)'
}

h2_persona_hikari_voice() {
  fresh_app; seed_remote; provider_room "e2e-히카리방" "hikari"; start_app
  post "e2e-히카리방" "민수" "뭐 하고 있어?"
  wait_for "히카리 답장 도착" 60 '[ -n "$(reply_for e2e-히카리방)" ]' || return 1
  local r
  r=$(reply_for e2e-히카리방)
  echo "    답장: $r" | tee -a "$SUMMARY"
  case "$r" in *-*|*히카리*) ;; *) warn "H2 히카리 말투 표시(- 또는 '히카리')가 없음 — 모델 답은 매번 달라 실패로 치지 않음";; esac
  return 0
}

h3_memory_used_only_for_this_room() {
  fresh_app; seed_remote; provider_room "e2e-기억방" "heo-dongun"
  cat > "$TMP/mem.json" <<'EOF'
[{"id":"m1","scope":"PERSON","room":"e2e-기억방","person":"민수","text":"고양이 이름은 나비","source":"user","pinned":true,"createdAt":1,"updatedAt":1},
 {"id":"m2","scope":"PERSON","room":"e2e-다른방","person":"민수","text":"고양이 이름은 초코","source":"user","pinned":true,"createdAt":1,"updatedAt":1}]
EOF
  push_file "$TMP/mem.json" "$(memory_file e2e-기억방)"
  start_app
  local try r
  for try in 1 2; do
    post "e2e-기억방" "민수" "내 고양이 이름 기억나? 이름만 말해줘"
    wait_for "기억방 답장" 60 '[ "$(replies | grep -c "^e2e-기억방")" -ge '"$try"' ]' || return 1
    r=$(reply_for e2e-기억방)
    echo "    답장($try): $r" | tee -a "$SUMMARY"
    case "$r" in *초코*) return 1;; *나비*) return 0;; esac
    sleep 13
  done
  return 1
}

h4_memory_grows_from_conversation() {
  fresh_app; seed_remote; start_app
  local i lines
  lines=("지우|이번 스터디 언제 해?" "민수|매주 목요일 저녁 8시에 하자" "지우|장소는?" "민수|학교 도서관 3층 세미나실"
         "수아|나 다음 주는 시험이라 못 가" "민수|교재는 코틀린 인 액션" "지우|나 커피 알레르기 있어서 카페는 빼줘" "민수|알겠어 도서관으로"
         "수아|간식은 내가 챙길게" "지우|굿" "민수|발표는 돌아가면서" "지우|첫 발표 누가 해" "민수|내가 할게" "수아|고마워"
         "지우|ㅋㅋ" "민수|그럼 목요일에 봐" "수아|ㅇㅋ" "지우|ㅇㅇ" "민수|늦지 말기" "수아|넹")
  for i in "${lines[@]}"; do post "e2e-스터디방" "${i%%|*}" "${i#*|}"; sleep 0.3; done
  wait_for "기억 자동 추가" 90 'runas "cat $(memory_file e2e-스터디방) 2>/dev/null" | grep -q "\"source\":\"summary\""' &&
    echo "    추가된 기억 $(runas "cat $(memory_file e2e-스터디방)" | grep -o '"text":"[^"]*"' | wc -l | tr -d ' ')개" | tee -a "$SUMMARY"
}

# ---------------------------------------------------------------- 실행

adbq get-state >/dev/null 2>&1 || { echo "adb 기기가 없습니다" >&2; exit 2; }
[ -f "$APK" ] || { echo "APK 가 없습니다: $APK (./gradlew assembleDebug)" >&2; exit 2; }
adbq install -r "$APK" >/dev/null || { echo "설치 실패" >&2; exit 2; }
adbq logcat -c
echo "기기: $(adbq shell getprop ro.product.model | tr -d '\r') / API $(adbq shell getprop ro.build.version.sdk | tr -d '\r')" | tee "$SUMMARY"

want E1 && { e1_capture_without_config; result "E1 설정 없는 방도 수집만 한다" $?; }
want E2 && { e2_ai_off_keeps_capture; result "E2 AI 답장 OFF 여도 수집은 계속" $?; }
want E3 && { e3_canned_reply_roundtrip; result "E3 고정 답장이 RemoteInput 으로 전송된다" $?; }
want E4 && { e4_keyword_trigger; result "E4 키워드가 있을 때만 답장" $?; }
want E5 && { e5_blocked_sender; result "E5 차단 발화자에게는 답장 안 함" $?; }
want E6 && { e6_duplicate_guard; result "E6 같은 알림 두 번이면 답장 한 번" $?; }
want E7 && { e7_burst_keeps_order; result "E7 연속 15건 순서대로 수집" $?; }
want E9 && { e9_kakao_group_room_name; result "E9 단톡 모양 알림은 단톡 방 이름으로 기록" $?; }
want F1 && { f1_room_log_keeps_every_message; result "F1 모든 메시지가 방 기록에 쌓인다" $?; }
if [ -n "${NVIDIA_API_KEY:-}" ] || [ -n "${HIVE_API_KEY:-}" ]; then
  want H1 && { h1_remote_reply_roundtrip; result "H1 원격 답장이 RemoteInput 으로 전송된다" $?; }
  want H2 && { h2_persona_hikari_voice; result "H2 히카리 페르소나 방 답장" $?; }
  want H3 && { h3_memory_used_only_for_this_room; result "H3 이 방 기억만 답장에 쓴다" $?; }
  want H4 && { h4_memory_grows_from_conversation; result "H4 대화가 쌓이면 기억이 자동으로 생긴다" $?; }
else
  skip "H1~H4 (NVIDIA_API_KEY·HIVE_API_KEY 없음)"
fi
want E8 && { e8_no_crash; result "E8 앱 크래시 없음" $?; }

echo "합계: 통과 $PASS · 실패 $FAIL" | tee -a "$SUMMARY"
[ "$FAIL" -eq 0 ]
