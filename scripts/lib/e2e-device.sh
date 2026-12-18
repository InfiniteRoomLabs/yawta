# shellcheck shell=bash
# shellcheck disable=SC2034 # e2e_serials and e2e_listed are the results e2e_pick_devices hands to the script that sourced this
# Which devices the `e2e` step of the gate may run the instrumented tests on (scripts/check.sh,
# TESTING.md, spec section 10, K-18). Sourced, never run: no shebang, no mise task. The test task
# installs the debug build on every device it is given and removes the app, data included, when it
# ends, so a device is used only when that is the user's own wish or cannot hurt anything:
#
#   - a device named in E2E_DEVICE_SERIAL (the caller asked for it);
#   - an emulator (`ro.kernel.qemu` is 1) on which the app is PROVEN absent.
#
# Absent is believed only from a device that has finished booting, whose `pm list packages`
# lists the platform's own package (a positive control: an empty or failed answer from a package
# manager that is not up yet says nothing), and whose `pm list packages` and `dumpsys package`
# hold no copy of the app. `pm path` is not used: it sees only the current user, and answers
# empty with status 0 for about 16 seconds while an emulator boots, so an app installed there, or
# installed for another user only, read as absent and was replaced and then removed. The same
# guard is scripts/lib/device.sh's (Phase 9.2): when the app's absence cannot be shown, the step
# fails and says so; it never guesses and never takes the device.

# e2e_app_on <adb> <serial> <application id>: whether the app is on the device. Status 0: it is,
# for any user or with its data kept; 1: it is not, which this has shown; 2: this could not tell.
e2e_app_on() {
  local adb=$1 serial=$2 app=$3 work booted result=2
  work=$(mktemp -d) || return 2
  booted=$("$adb" -s "$serial" shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r') || booted=""
  if [ "$booted" = 1 ] &&
    "$adb" -s "$serial" shell pm list packages </dev/null 2>/dev/null | tr -d '\r' >"$work/packages" &&
    "$adb" -s "$serial" shell dumpsys package "$app" </dev/null 2>/dev/null | tr -d '\r' >"$work/package" &&
    grep -qx 'package:android' "$work/packages"; then
    if grep -qx "package:$app" "$work/packages" || grep -qF "Package [$app]" "$work/package"; then
      result=0
    else
      result=1
    fi
  fi
  rm -rf "$work"
  return "$result"
}

# e2e_pick_devices <adb> <E2E_DEVICE_SERIAL text> <application id>: prints what it decides for each
# device adb lists, and sets e2e_serials (the serials to run on, comma-separated, possibly none) and
# e2e_listed (one "<serial> <state>" line per device adb lists). Status 0: go on (with those serials,
# or with none, which means the managed device); 1: the step must fail, and the reason was printed.
e2e_pick_devices() {
  local adb=$1 wanted=$2 app=$3 listing serial state known named missing=""
  wanted="${wanted//[[:space:]]/}"
  e2e_serials=""
  e2e_listed=""
  if ! listing=$("$adb" devices); then
    echo "e2e: the repository's adb (.android-sdk/platform-tools) could not list devices; its own message is above."
    return 1
  fi
  # "<serial> <state>" per device ("no permissions (...)" is a state too); Windows adb ends its lines with CR.
  e2e_listed=$(printf '%s\n' "$listing" | tr -d '\r' |
    awk 'NR > 1 && NF >= 2 { serial = $1; $1 = ""; sub(/^[[:space:]]+/, ""); print serial, $0 }')
  while read -r serial state; do
    [ -n "$serial" ] || continue
    if [ "$state" != device ]; then
      echo "e2e: not using $serial: adb reports it as '$state'."
    elif [[ ",$wanted," == *",$serial,"* ]]; then
      e2e_serials="${e2e_serials:+$e2e_serials,}$serial"
    elif [ "$("$adb" -s "$serial" shell getprop ro.kernel.qemu </dev/null | tr -d '\r' || true)" != 1 ]; then
      echo "e2e: not using $serial: it is not an emulator. Name it in E2E_DEVICE_SERIAL to run on it; the run installs the debug build and removes the app, data included, when it ends, and it sets verifier_verify_adb_installs to 0 there (the line printed before a run on a named device says more)."
    else
      known=0
      e2e_app_on "$adb" "$serial" "$app" || known=$?
      case "$known" in
      0)
        echo "e2e: not using $serial: $app is installed there (for some user, or with its data kept). Name it in E2E_DEVICE_SERIAL to run on it; the run replaces the app and removes it, data included, when it ends."
        ;;
      1)
        e2e_serials="${e2e_serials:+$e2e_serials,}$serial"
        ;;
      *)
        echo "e2e: cannot tell whether $app is installed on the emulator $serial: it has not finished booting, or its package manager did not answer with the platform's own package. The run would replace the app and remove it, data included, so this step does not guess: wait until the emulator is ready (or until adb lists nothing, after a managed device run) and run again, or name it in E2E_DEVICE_SERIAL."
        return 1
        ;;
      esac
    fi
  done <<<"$e2e_listed"
  # A serial named in E2E_DEVICE_SERIAL that adb does not list as a usable device fails the step:
  # falling through to another device or the managed one would run the tests somewhere the caller
  # did not ask for.
  IFS=, read -r -a named <<<"$wanted"
  for serial in ${named[@]+"${named[@]}"}; do
    [ -n "$serial" ] || continue
    [[ ",$e2e_serials," == *",$serial,"* ]] || missing="${missing:+$missing, }$serial"
  done
  if [ -n "$missing" ]; then
    echo "e2e: E2E_DEVICE_SERIAL names $missing, which adb does not list as a usable device. adb lists: ${e2e_listed:-nothing}"
    echo "e2e: connect the device, or correct or unset E2E_DEVICE_SERIAL; this step fails rather than runs elsewhere."
    return 1
  fi
  return 0
}
