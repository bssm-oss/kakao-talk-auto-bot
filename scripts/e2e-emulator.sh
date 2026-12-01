#!/usr/bin/env bash
# 헤드리스 에뮬레이터 e2e: 가짜 카카오톡 알림(답장 버튼 포함) → 수집 → 답장 결정 → RemoteInput 으로 답장 전송까지.
#
# 준비: debug APK(가짜 알림·답장 수신기는 src/debug 에만 있다), adb 로 연결된 에뮬레이터 1대.
#   emulator -avd <AVD> -no-window -no-audio -no-boot-anim &
#   ./gradlew assembleDebug
#   scripts/e2e-emulator.sh                # 기본 시나리오(네트워크 없음)
#   scripts/e2e-emulator.sh --only E3      # 시나리오 하나만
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
want E8 && { e8_no_crash; result "E8 앱 크래시 없음" $?; }

echo "합계: 통과 $PASS · 실패 $FAIL" | tee -a "$SUMMARY"
[ "$FAIL" -eq 0 ]
