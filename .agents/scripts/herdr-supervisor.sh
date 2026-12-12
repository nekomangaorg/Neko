#!/usr/bin/env bash
# Manage Herdr tabs and sibling panes for the Neko supervisor agent.
# Collapses multi-step Herdr JSON inspection and pane lifecycle work into single commands.

set -euo pipefail

SUBAGENT_NAME_REGEX='^(research|builder|fixer|critic|test-pilot|build-foreman|docs-steward|migration-guardian|bug-investigator|pr-reviewer|supervisor)-'
IDLE_SHELL_REGEX='^(bash|zsh|fish|sh|dash|ash|nu|elvish|tcsh|csh)$'

usage() {
  cat <<'EOF'
Usage:
  herdr-supervisor.sh init <task-slug>
  herdr-supervisor.sh cleanup
  herdr-supervisor.sh spawn <role> <agent-name> [--model <id>] [--effort <low|medium|high>] [--cwd <dir>]

Commands:
  init     Verify Herdr, rename the current tab and pane agent, and close leftover supervisor panes.
  cleanup  Close leftover supervisor sibling panes in the current tab without renaming.
  spawn    Split a sibling pane with readable layout and start a right-sized agy subagent.

Roles:
  Read-only (--agent passed): critic, bug-investigator, migration-guardian
  Write-capable / research:   self, builder, fixer, research, test-pilot, build-foreman, docs-steward, pr-reviewer
EOF
}

die() {
  printf 'herdr-supervisor: %s\n' "$*" >&2
  exit 1
}

require_deps() {
  command -v herdr >/dev/null 2>&1 || die "herdr binary not found in PATH"
  command -v jq >/dev/null 2>&1 || die "jq binary not found in PATH"
  if [[ "${HERDR_ENV:-}" != "1" ]]; then
    die "not running inside Herdr (HERDR_ENV != 1)"
  fi
}

load_current_context() {
  local current_json
  if ! current_json="$(herdr pane current --current 2>&1)"; then
    die "herdr server unreachable: $current_json"
  fi

  CUR_PANE_ID="$(jq -r '.result.pane.pane_id // empty' <<<"$current_json")"
  CUR_TAB_ID="$(jq -r '.result.pane.tab_id // empty' <<<"$current_json")"
  CUR_WS_ID="$(jq -r '.result.pane.workspace_id // empty' <<<"$current_json")"
  CUR_CWD="$(jq -r '.result.pane.cwd // empty' <<<"$current_json")"

  [[ -n "$CUR_PANE_ID" && -n "$CUR_TAB_ID" && -n "$CUR_WS_ID" ]] || die "failed to resolve current Herdr pane context"
}

sanitize_slug() {
  local raw="$1"
  local cleaned
  cleaned="$(printf '%s' "$raw" | tr '[:upper:]' '[:lower:]' | sed -E 's/[^a-z0-9_-]+/-/g; s/^-+//; s/-+$//')"
  if [[ -z "$cleaned" || ! "$cleaned" =~ ^[a-z] ]]; then
    cleaned="task-${cleaned:-run}"
  fi
  printf '%s' "$cleaned"
}

unique_agent_name() {
  local base="$1"
  local exclude_pane_id="${2:-}"
  local agents_json="$3"

  base="$(sanitize_slug "$base")"
  base="${base:0:32}"

  local candidate="$base"
  local suffix=2
  while jq -e --arg name "$candidate" --arg ex "$exclude_pane_id" '
    (.result.agents // [])
    | any(((.agent_name // .name // "") == $name) and (.pane_id != $ex))
  ' <<<"$agents_json" >/dev/null; do
    local suf="-${suffix}"
    local max_len=$((32 - ${#suf}))
    candidate="${base:0:$max_len}${suf}"
    suffix=$((suffix + 1))
  done

  printf '%s' "$candidate"
}

close_leftover_panes() {
  local panes_json agents_json
  panes_json="$(herdr pane list --workspace "$CUR_WS_ID")"
  agents_json="$(herdr agent list)"

  local closed=()
  local skipped=()

  while IFS=$'\t' read -r sib_pane sib_agent; do
    [[ -n "$sib_pane" ]] || continue
    [[ "$sib_pane" != "$CUR_PANE_ID" ]] || continue

    local sib_agent_name
    sib_agent_name="$(jq -r --arg p "$sib_pane" '
      (.result.agents // [])
      | map(select(.pane_id == $p))
      | .[0]
      | (.agent_name // .name // "")
    ' <<<"$agents_json")"

    local should_close=false
    if [[ "$sib_agent_name" =~ $SUBAGENT_NAME_REGEX ]]; then
      should_close=true
    elif [[ "$sib_agent" == "agy" ]]; then
      should_close=true
    elif [[ -z "$sib_agent" ]]; then
      local proc_json fg_names
      if proc_json="$(herdr pane process-info --pane "$sib_pane" 2>/dev/null)"; then
        fg_names="$(jq -r '(.result.process_info.foreground_processes // []) | map(.name // "") | .[]' <<<"$proc_json")"
        local all_shells=true
        while IFS= read -r pname; do
          [[ -n "$pname" ]] || continue
          if [[ ! "$pname" =~ $IDLE_SHELL_REGEX ]]; then
            all_shells=false
            break
          fi
        done <<<"$fg_names"
        if [[ "$all_shells" == true ]]; then
          should_close=true
        fi
      fi
    fi

    if [[ "$should_close" == true ]]; then
      if herdr pane close "$sib_pane" >/dev/null 2>&1; then
        closed+=("$sib_pane")
      else
        skipped+=("$sib_pane")
      fi
    else
      skipped+=("$sib_pane")
    fi
  done < <(jq -r --arg tab "$CUR_TAB_ID" --arg self "$CUR_PANE_ID" '
    (.result.panes // [])
    | map(select(.tab_id == $tab and .pane_id != $self))
    | .[]
    | [.pane_id, (.agent // "")]
    | @tsv
  ' <<<"$panes_json")

  local closed_str skipped_str
  closed_str="$(IFS=,; printf '%s' "${closed[*]:-}")"
  skipped_str="$(IFS=,; printf '%s' "${skipped[*]:-}")"
  printf 'closed=[%s] skipped=[%s]' "$closed_str" "$skipped_str"
}

cmd_init() {
  [[ $# -ge 1 ]] || die "init requires <task-slug>"
  local slug
  slug="$(sanitize_slug "$1")"

  require_deps
  load_current_context

  local agents_json agent_name
  agents_json="$(herdr agent list)"
  agent_name="$(unique_agent_name "supervisor-${slug}" "$CUR_PANE_ID" "$agents_json")"

  herdr tab rename "$CUR_TAB_ID" "supervisor: ${slug}" >/dev/null
  herdr agent rename "$CUR_PANE_ID" "$agent_name" >/dev/null

  local cleanup_summary
  cleanup_summary="$(close_leftover_panes)"

  printf 'herdr=ok tab=%s pane=%s agent=%s %s\n' "$CUR_TAB_ID" "$CUR_PANE_ID" "$agent_name" "$cleanup_summary"
}

cmd_cleanup() {
  require_deps
  load_current_context

  local cleanup_summary
  cleanup_summary="$(close_leftover_panes)"
  printf 'herdr=ok tab=%s pane=%s %s\n' "$CUR_TAB_ID" "$CUR_PANE_ID" "$cleanup_summary"
}

default_tier_for_role() {
  local role="$1"
  case "$role" in
    research|build-foreman|docs-steward)
      DEFAULT_MODEL="gemini-4-carbon-low"
      DEFAULT_EFFORT="low"
      ;;
    test-pilot|pr-reviewer|migration-guardian|self|builder|fixer)
      DEFAULT_MODEL="gemini-4-carbon-medium"
      DEFAULT_EFFORT="medium"
      ;;
    critic|bug-investigator)
      DEFAULT_MODEL="gemini-4-neon-medium"
      DEFAULT_EFFORT="medium"
      ;;
    *)
      die "unknown role: $role"
      ;;
  esac
}

is_readonly_agent_role() {
  case "$1" in
    critic|bug-investigator|migration-guardian) return 0 ;;
    *) return 1 ;;
  esac
}

choose_split_target() {
  local layout_json
  layout_json="$(herdr pane layout --pane "$CUR_PANE_ID")"

  # Prefer splitting the largest existing sibling pane to keep the supervisor pane wide.
  local sibling_info
  sibling_info="$(jq -r --arg self "$CUR_PANE_ID" '
    (.result.layout.panes // [])
    | map(select(.pane_id != $self))
    | sort_by(-((.rect.height // 0) * (.rect.width // 0)))
    | .[0] // empty
    | [.pane_id, (.rect.width // 0), (.rect.height // 0)]
    | @tsv
  ' <<<"$layout_json")"

  if [[ -n "$sibling_info" ]]; then
    local sib_id sib_w sib_h
    IFS=$'\t' read -r sib_id sib_w sib_h <<<"$sibling_info"
    SPLIT_TARGET="$sib_id"
    if (( sib_w > sib_h * 3 )); then
      SPLIT_DIR="right"
    else
      SPLIT_DIR="down"
    fi
    return
  fi

  local self_w self_h
  IFS=$'\t' read -r self_w self_h < <(jq -r --arg self "$CUR_PANE_ID" '
    (.result.layout.panes // [])
    | map(select(.pane_id == $self))
    | .[0]
    | [(.rect.width // 120), (.rect.height // 40)]
    | @tsv
  ' <<<"$layout_json")

  SPLIT_TARGET="$CUR_PANE_ID"
  if (( self_w >= self_h * 2 || self_w >= 100 )); then
    SPLIT_DIR="right"
  else
    SPLIT_DIR="down"
  fi
}

cmd_spawn() {
  [[ $# -ge 2 ]] || die "spawn requires <role> <agent-name>"
  local role="$1"
  local raw_name="$2"
  shift 2

  default_tier_for_role "$role"
  local model="$DEFAULT_MODEL"
  local effort="$DEFAULT_EFFORT"
  local cwd="${PWD}"

  while [[ $# -gt 0 ]]; do
    case "$1" in
      --model)
        [[ $# -ge 2 ]] || die "--model requires a value"
        model="$2"
        shift 2
        ;;
      --effort)
        [[ $# -ge 2 ]] || die "--effort requires a value"
        effort="$2"
        shift 2
        ;;
      --cwd)
        [[ $# -ge 2 ]] || die "--cwd requires a value"
        cwd="$2"
        shift 2
        ;;
      *)
        die "unknown spawn option: $1"
        ;;
    esac
  done

  require_deps
  load_current_context

  local agents_json agent_name
  agents_json="$(herdr agent list)"
  agent_name="$(unique_agent_name "$raw_name" "" "$agents_json")"

  choose_split_target

  local split_json new_pane_id
  split_json="$(herdr pane split "$SPLIT_TARGET" --direction "$SPLIT_DIR" --cwd "$cwd" --no-focus)"
  new_pane_id="$(jq -r '.result.pane.pane_id // empty' <<<"$split_json")"
  [[ -n "$new_pane_id" ]] || die "failed to read pane_id from herdr pane split"

  local start_args=(--model "$model" --effort "$effort")
  if is_readonly_agent_role "$role"; then
    start_args=(--agent "$role" "${start_args[@]}")
  fi

  herdr agent start "$agent_name" --kind agy --pane "$new_pane_id" -- "${start_args[@]}" >/dev/null

  printf 'spawned role=%s name=%s pane=%s split=%s:%s model=%s effort=%s\n' \
    "$role" "$agent_name" "$new_pane_id" "$SPLIT_TARGET" "$SPLIT_DIR" "$model" "$effort"
}

main() {
  local cmd="${1:-}"
  case "$cmd" in
    init)
      shift
      cmd_init "$@"
      ;;
    cleanup)
      shift
      cmd_cleanup "$@"
      ;;
    spawn)
      shift
      cmd_spawn "$@"
      ;;
    -h|--help|"")
      usage
      exit 0
      ;;
    *)
      usage >&2
      die "unknown command: $cmd"
      ;;
  esac
}

main "$@"
