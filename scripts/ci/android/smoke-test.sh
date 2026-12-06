#!/bin/bash

# Installs the APK in the booted emulator (emulator.sh) and runs the scripted UI cases with the ui helper: the mandatory
# PIN, onboarding to the chat list, a local group, then the chat list with the top bar (the default) and with the reachable toolbar, then
# the previous message recalled with [↑] and [↓], a voice message recorded with [mic] from the row above the prompt, tests/fixtures/test.jpg and logo-large-rgba.png picked in the system's image picker and sent in the group.
# Usage: scripts/ci/android/smoke-test.sh <apk> <output dir> [start|onboarding|layouts|backend]
# With "start" it stops at the first screen, for an agent to go on from; with "onboarding", at the chat list. "backend"
# also adds the test SMP server (NAMES_SERVER, from backend.sh, reached through emulator.sh reverse) under Your servers
# and tests it, before both layouts.
# Each step saves a numbered screenshot, the accessibility tree and the text on screen to the output dir, prints the
# text to the log, and adds a line to steps.log there; logcat is in app.log. What the screens show is checked without
# stopping: every check is listed in checks.txt and the job summary, and the test fails at the end if any failed.
# The app keeps running for later steps of the job, which get UI_OUT.

set -euo pipefail

apk=$1
export UI_OUT=$2
cases=${3:-layouts}
case "$cases" in
  start | onboarding | layouts | backend) ;;
  *)
    echo "error: unknown case \"$cases\": start, onboarding, layouts (the default) or backend"
    exit 1
    ;;
esac
package=com.balkanbug.chat
local_chat="seeded notes"
# the profile name is claimed in the directory, where a name is taken once: each run has its own
profile_name="ci-$(date +%s)"
search_field="Search or paste Shapat link"
ui=$(dirname "$0")/ui
fixtures=$(dirname "$0")/../../../tests/fixtures
checks=$UI_OUT/checks.txt
mkdir -p "$UI_OUT"
: > "$checks"
if [ -n "${GITHUB_ENV:-}" ]; then
  echo "UI_OUT=$UI_OUT" >> "$GITHUB_ENV"
fi

report_checks() {
  [ -s "$checks" ] || return 0
  echo "::group::checks"
  cat "$checks"
  echo "::endgroup::"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    {
      echo "### Smoke test checks"
      echo
      sed 's/^/- /' "$checks"
    } >> "$GITHUB_STEP_SUMMARY"
  fi
}

finish() {
  local status=$?
  if [ "$status" -ne 0 ]; then
    "$ui" shot final || true
  fi
  echo "::group::the core and crashes in logcat"
  grep -E 'ndk_translation|SIMPLEX *: (start|App crashed)|AndroidRuntime: (FATAL EXCEPTION|Process: )|Fatal signal' "$UI_OUT/app.log" | head -n 100 || true
  echo "::endgroup::"
  report_checks
  exit "$status"
}
trap finish EXIT

fail() {
  echo "error: $*"
  exit 1
}

check() {
  local what=$1
  shift
  if "$@"; then
    echo "PASS $what" | tee -a "$checks"
  else
    echo "FAIL $what" | tee -a "$checks"
    echo "::error::$what"
  fi
}

# A crash: the app logs its own under SIMPLEX ("App crashed"), Android's FATAL EXCEPTION covers one before the app's
# handler is set, and a native fatal signal names the process by the last 15 characters of its name. Not any line
# with "error" or from AndroidRuntime, which logs every uiautomator dump.
app_running() {
  ! grep -q 'SIMPLEX *: App crashed' "$UI_OUT/app.log" &&
    ! grep -A 1 'FATAL EXCEPTION' "$UI_OUT/app.log" | grep -q "Process: $package," &&
    ! grep -q "Fatal signal .*(${package: -15})" "$UI_OUT/app.log" &&
    adb shell pidof "$package" > /dev/null
}

y_of() {
  local pos
  pos=$("$ui" find "$1") || return 1
  cut -d ' ' -f 2 <<< "$pos"
}

above() {
  local a b
  a=$(y_of "$1") || return 1
  b=$(y_of "$2") || return 1
  [ "$a" -lt "$b" ]
}

screen_height() {
  adb shell wm size | sed -n 's/^Physical size: [0-9]*x//p'
}

# Back closes one screen at a time, here between the screens of Settings, which cover the chat list without removing it
# from the tree: a restart is what returns to the chat list.
back_to() {
  for _ in 1 2 3 4 5; do
    "$ui" find "$1" > /dev/null 2>&1 && return 0
    "$ui" key BACK
  done
  "$ui" find "$1" > /dev/null
}

# On a first start the chat list can show for a moment before onboarding, long enough to open its What's new sheet over
# the first screen: it is closed and noted, not failed.
first_screen() {
  local deadline=$((SECONDS + 180))
  until "$ui" find "Get started" > /dev/null 2>&1; do
    app_running || return 1
    if "$ui" find "New in" > /dev/null 2>&1; then
      echo "NOTE the What's new sheet covered the first onboarding screen" | tee -a "$checks"
      "$ui" shot whats-new-over-onboarding
      "$ui" click-text OK
    fi
    [ "$SECONDS" -lt "$deadline" ] || return 1
    sleep 1
  done
}

# The app opens only with a PIN: the first screen of a new install sets it, with no way to skip it. The PIN is UI_PIN of
# the ui helper, which enters it after each restart.
set_pin() {
  "$ui" wait "Set your PIN" 180 || return 1
  "$ui" shot set-pin
  check "the PIN can't be skipped" not_found "Cancel"
  "$ui" pin
  "$ui" click-text "Save" 10
  "$ui" wait "Confirm passcode" 10 || return 1
  "$ui" pin
  "$ui" click-text "Confirm" 10
}

# After Your network Android asks about instant notifications, in front of the conditions: the app's alert, then the
# system's battery dialog, each with "Allow". The conditions show for a moment between the two.
allow_notifications_and_accept() {
  local deadline=$((SECONDS + 120))
  until "$ui" find "0:chats" > /dev/null 2>&1; do
    if "$ui" find "Allow" > /dev/null 2>&1; then
      "$ui" shot notifications
      "$ui" click-text "Allow"
    elif "$ui" find "Accept" > /dev/null 2>&1; then
      "$ui" shot network-commitments
      "$ui" click-text "Accept"
    fi
    [ "$SECONDS" -lt "$deadline" ] || return 1
    sleep 1
  done
}

# The centre "x y" of the first text field below the text, which may have neither a text nor a placeholder.
field_below() {
  local y
  y=$(y_of "$1") || return 1
  "$ui" tree | sed -n -E 's/^EditText .* at ([0-9]+),([0-9]+) size ([0-9]+)x([0-9]+).*/\1 \2 \3 \4/p' |
    awk -v y="$y" '$2 > y { print $1 + int($3 / 2), $2 + int($4 / 2); exit }'
}

# The centre "x y" of the switch in the row of the text.
switch_of() {
  local y
  y=$(y_of "$1") || return 1
  "$ui" tree | sed -n -E 's/.* at ([0-9]+),([0-9]+) size ([0-9]+)x([0-9]+) .*checkable.*/\1 \2 \3 \4/p' |
    awk -v y="$y" '$2 <= y && y <= $2 + $4 { print $1 + int($3 / 2), $2 + int($4 / 2); exit }'
}

# The [⚙] config key of the home screen's key bar.
open_settings() {
  "$ui" click-text "config" 10
}

# Green pixels of the test status left of a server's host name: SimplexGreen, the tick of a server that passed its test.
green_before() {
  local x y l t r b png
  read -r x y l t r b < <("$ui" find "$1") || return 1
  "$ui" shot "$2" > /dev/null || return 1
  png=$(find "$UI_OUT" -maxdepth 1 -name "*-$2.png" | sort | tail -n 1)
  convert "$png" -alpha off -crop "${l}x$((b - t))+0+$t" +repage -fuzz 20% -fill black +opaque 'rgb(77,218,103)' \
    -fill white -opaque 'rgb(77,218,103)' -colorspace Gray -format '%[fx:round(mean*w*h)]' info:
}

# Waits up to 60 s for Test servers to finish: the test status turns green, or the app shows that the test failed.
server_tested() {
  local deadline=$((SECONDS + 60)) green
  while [ "$SECONDS" -lt "$deadline" ]; do
    if "$ui" find "Server test failed" > /dev/null 2>&1; then
      "$ui" shot server-test-failed
      return 1
    fi
    green=$(green_before 127.0.0.1 server-test) || return 1
    echo "green pixels before the test server's host: $green"
    if [ "$green" -ge 50 ]; then
      return 0
    fi
    sleep 2
  done
  return 1
}

# Settings > Network & servers > Your servers: the test SMP server added, tested and saved. Its address has 127.0.0.1,
# which the emulator forwards to the runner's.
test_server() {
  local x y
  open_settings
  "$ui" click-text "Network & servers" 10
  "$ui" click-text "Your servers" 10
  "$ui" click-text "Add server" 10
  "$ui" click-text "Enter server manually" 10
  "$ui" wait "Your server address" 10
  read -r x y < <(field_below "Your server address") || fail "no address field for the new server"
  "$ui" click "$x" "$y"
  "$ui" type "$NAMES_SERVER"
  # a server entered by hand is off, and Test servers tests only the servers that are on
  read -r x y < <(switch_of "Use for new connections") || fail "no \"Use for new connections\" switch"
  "$ui" click "$x" "$y"
  "$ui" shot new-server
  back_to "Test servers" || fail "no Your servers after adding the server"
  "$ui" wait 127.0.0.1 10
  "$ui" click-text "Test servers"
  check "the test SMP server passes Test servers" server_tested
  back_to "Save servers" || fail "no Network & servers after Your servers"
  "$ui" click-text "Save servers"
  "$ui" shot servers-saved
  "$ui" relaunch
}

# A group of the user's own, from [+] new of the home screen's key bar, then [grp] new group of "shapat add". The new group's name field has the focus.
create_local_chat() {
  "$ui" click-text "New" 10
  "$ui" click-text "New group" 10
  "$ui" wait "Enter group name" 10
  "$ui" type "$local_chat"
  "$ui" wait "$local_chat" 10
  "$ui" shot new-group
  "$ui" click-text "Create group" 10
  # the app offers to invite members once it has created the group; without contacts it has no "Skip inviting members"
  "$ui" wait "Invite members" 30
  "$ui" shot group-created
  "$ui" relaunch
  "$ui" wait "$local_chat" 30
  "$ui" shot local-chat
}

# The Shapat home: the group listed, none of the SimpleX connect cards.
check_home() {
  "$ui" shot home
  check "home: \"$local_chat\" listed" "$ui" find "$local_chat"
  check "home: no one-time link card" not_found "New 1-time link"
  check "home: no paste or scan card" not_found "Paste link / Scan"
}

not_found() { ! "$ui" find "$1"; }

add_images() {
  adb push "$fixtures/logo-large-rgba.png" /sdcard/Pictures/simplex-logo/simplex-logo.png
  adb push "$fixtures/test.jpg" /sdcard/Pictures/test-card/test-card.jpg
  for image in simplex-logo/simplex-logo.png test-card/test-card.jpg; do
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$image" > /dev/null
  done
}

sent_files() {
  adb shell run-as "$package" ls files/app_files 2> /dev/null | grep -c "^IMG_.*\.$1\$" || true
}

sent_file() {
  local deadline=$((SECONDS + 30))
  until [ "$(sent_files "$1")" -gt "$2" ]; do
    [ "$SECONDS" -lt "$deadline" ] || return 1
    sleep 1
  done
}

core_returned_no_image() {
  grep -c "core returned no image" "$UI_OUT/app.log" || true
}

send_image() {
  local folder=$1 ext=$2 sent no_image
  sent=$(sent_files "$ext")
  no_image=$(core_returned_no_image)
  "$ui" click-text "[att]" 10
  "$ui" click-text Image 10
  sleep 3
  "$ui" shot "picker-$ext"
  "$ui" click-text "$folder" 30 || fail "no $folder folder in the image picker"
  sleep 2
  "$ui" shot "picker-folder-$ext"
  "$ui" click-text Photo 30 || fail "no photo in the $folder folder of the image picker"
  if ! "$ui" wait "Cancel image preview" 10; then
    "$ui" shot "picker-selected-$ext"
    "$ui" click-text Done 5 || "$ui" click-text Add 5 || true
  fi
  check "$ext: the compose area shows the picked image" "$ui" wait "Cancel image preview" 30
  "$ui" shot "preview-$ext"
  "$ui" click-text "Send Message" 10
  check "$ext: the image is sent as a .$ext file" sent_file "$ext" "$sent"
  "$ui" shot "sent-$ext"
  check "$ext: the core resized the image" [ "$(core_returned_no_image)" -eq "$no_image" ]
}

message_is_sent() {
  "$ui" tree | awk -v message="$1" '
    /^EditText / && index($0, message) { draft = 1 }
    /^TextView / && index($0, message) { sent = 1 }
    END { exit !(sent && !draft) }
  '
}

send_from_keyboard() {
  local x y width height density message="Sent from the keyboard"
  "$ui" click-text "$local_chat" 10
  "$ui" wait "[att]" 10
  check "the compose area has no paperclip" not_found "Attach"
  "$ui" shot composer-empty
  read -r x y < <(field_below "$local_chat") || fail "no compose text field"
  adb shell settings put secure show_ime_with_hard_keyboard 1
  "$ui" click "$x" "$y"
  "$ui" type "$message"
  "$ui" shot composer-keyboard

  # On the emulator's portrait keyboard, the editor action is the bottom-right key above the navigation bar.
  read -r width height < <(adb shell wm size | tail -1 | tr -d '\r' | sed -E 's/.* ([0-9]+)x([0-9]+)$/\1 \2/')
  density=$(adb shell wm density | tail -1 | tr -d '\r' | awk '{ print $NF }')
  "$ui" click "$((width - 26 * density / 160))" "$((height - 50 * density / 160))"
  check "the keyboard sends the message and clears the composer" message_is_sent "$message"
  "$ui" shot composer-sent
  "$ui" key BACK
}

draft_has() { "$ui" tree | grep '^EditText ' | grep -qF -- "$1"; }
draft_lacks() { ! draft_has "$1"; }

# [↑] opens the row above the prompt, left of [att]: like the Up arrow in a shell it puts the previous message sent in
# this chat into the field as a new message; [↓] shows while going back, and after the newest gives back the draft.
recall_with_history_key() {
  local up att up_y att_y message="Sent from the keyboard"
  "$ui" wait "[↑]" 10 || fail "no [↑]"
  up=$(x_of "[↑]") || fail "no [↑]"
  att=$(x_of "[att]") || fail "no [att]"
  up_y=$(y_of "[↑]") || fail "no [↑]"
  att_y=$(y_of "[att]") || fail "no [att]"
  check "[↑] is left of [att]" [ "$up" -lt "$att" ]
  check "[↑] and [att] are in one row" [ "$up_y" -eq "$att_y" ]
  check "no [↓] before going back" not_found "[↓]"
  "$ui" click-text "[↑]" 10
  check "[↑] puts the previous sent message into the field" draft_has "$message"
  "$ui" shot composer-history
  "$ui" click-text "[↓]" 10
  check "[↓] after the newest message gives back the empty draft" draft_lacks "$message"
  check "[↓] is gone after returning to the draft" not_found "[↓]"
  "$ui" shot composer-history-back
}

x_of() {
  local pos
  pos=$("$ui" find "$1") || return 1
  cut -d ' ' -f 1 <<< "$pos"
}

voice_files() {
  adb shell run-as "$package" ls files/app_files 2> /dev/null | grep -c '^voice_.*\.m4a$' || true
}

voice_file_sent() {
  local deadline=$((SECONDS + 30))
  until [ "$(voice_files)" -gt "$1" ]; do
    [ "$SECONDS" -lt "$deadline" ] || return 1
    sleep 1
  done
}

# [att] [mic] are in a row of their own above the prompt, left-aligned: a tap on [mic] starts a recording (the first
# one asks for the microphone when the app has no permission), [stop] in its place ends it, and the send key sends the voice message.
send_voice() {
  local att mic att_y mic_y field field_y sent
  "$ui" wait "[mic]" 10
  att=$(x_of "[att]") || fail "no [att]"
  mic=$(x_of "[mic]") || fail "no [mic]"
  att_y=$(y_of "[att]") || fail "no [att]"
  mic_y=$(y_of "[mic]") || fail "no [mic]"
  read -r field field_y < <(field_below "$local_chat") || fail "no compose text field"
  check "[mic] is right of [att]" [ "$att" -lt "$mic" ]
  check "[att] and [mic] are in one row" [ "$att_y" -eq "$mic_y" ]
  check "[att] and [mic] are above the message field" [ "$mic_y" -lt "$field_y" ]
  check "[att] starts left of the message field" [ "$att" -lt "$field" ]
  check "no microphone icon in the compose area" not_found "Record voice message"
  "$ui" shot composer-mic
  sent=$(voice_files)
  "$ui" click-text "[mic]" 10
  sleep 2
  # Without the microphone permission, the first tap asks for it and the next one records.
  if ! "$ui" find "[stop]" > /dev/null 2>&1; then
    if "$ui" find "While using the app" > /dev/null 2>&1; then
      "$ui" shot mic-permission
      "$ui" click-text "While using the app"
    elif "$ui" find "Allow" > /dev/null 2>&1; then
      "$ui" shot mic-permission
      "$ui" click-text "Allow"
    fi
    "$ui" click-text "[mic]" 10
  fi
  check "a tap on [mic] starts a recording with [stop] in its place" "$ui" wait "[stop]" 10
  sleep 3
  "$ui" shot recording
  "$ui" click-text "[stop]" 10
  check "[stop] ends the recording and [mic] is back" "$ui" wait "[mic]" 10
  "$ui" shot voice-preview
  "$ui" click-text "Send Message" 10
  check "the voice message is sent as an .m4a file" voice_file_sent "$sent"
  "$ui" shot voice-sent
}

send_images() {
  add_images
  send_image test-card jpg
  send_image simplex-logo png
}

# private routing to unknown servers only: the preset servers that would proxy to the test SMP server can't reach the
# runner's 127.0.0.1; developer tools at the debug level put the app's debug log in logcat
started=$SECONDS
# the app locks after 10 minutes in the background, not 30 s: the system's image picker covers it for longer under ARM translation
"$ui" start "$apk" NetworkSMPProxyMode=Unknown DeveloperTools=true LogLevel=DEBUG LocalAuthenticationLockDelay=600
set_pin || fail "no PIN screen 180 s after the start, or the PIN was not set: the app's crashes in logcat are below"
check "no chat list before the PIN is set: onboarding follows" not_found "0:chats"
first_screen || fail "no first onboarding screen 180 s after the start, or the app stopped: its crashes in logcat are below"
echo "first screen after $((SECONDS - started)) s"
"$ui" shot first-screen
if [ "$cases" = start ]; then
  echo "smoke test: the app shows its first screen"
  exit 0
fi

"$ui" click-text "Get started"
"$ui" click-text "Enter profile name" 30
"$ui" type "$profile_name"
"$ui" wait "$profile_name" 10
"$ui" shot profile-name
"$ui" click-text "Create profile"

"$ui" wait "Continue" 60
"$ui" shot your-network
"$ui" click-text "Continue"

allow_notifications_and_accept || fail "no chat list 120 s after Your network"
# The profile's name is claimed in the directory, and the home screen then shows it as the user's name. The directory
# is the real one: when the runner can't reach it the app still works, so that is noted, not failed.
if "$ui" wait "$profile_name" 60 > /dev/null; then
  echo "PASS directory: the home screen shows the name claimed for the profile" | tee -a "$checks"
else
  echo "NOTE directory: the profile's name is not on the home screen after 60 s" | tee -a "$checks"
fi
"$ui" shot home-name
"$ui" shot chat-list
echo "onboarding reached the chat list $((SECONDS - started)) s after the start"

if [ "$cases" != onboarding ]; then
  if [ "$cases" = backend ]; then
    : "${NAMES_SERVER:?NAMES_SERVER must be the test SMP server address}"
    test_server
  fi
  create_local_chat
  check_home
  send_from_keyboard
  recall_with_history_key
  send_voice
  send_images
fi
check "the app is running and logged no crash" app_running

if grep -q '^FAIL' "$checks"; then
  fail "the smoke test failed checks: $(grep -c '^FAIL' "$checks") of $(grep -cE '^(PASS|FAIL)' "$checks")"
fi
echo "smoke test passed: $cases"
