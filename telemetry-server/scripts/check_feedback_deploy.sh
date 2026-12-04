#!/usr/bin/env bash
# 反馈路由上线自检（#695）。
#
# 用法：
#   ./scripts/check_feedback_deploy.sh https://8.133.167.195/telemetry
#   ./scripts/check_feedback_deploy.sh http://127.0.0.1:18080 --admin-token "$TOKEN"
#   ./scripts/check_feedback_deploy.sh https://8.133.167.195/telemetry --write --admin-token "$TOKEN"
#
# 默认只读：不写任何数据。--write 会提交一条测试反馈，验证「私密不进公开流」与
# 删除闭环，并在退出前把它删掉（失败时也会尝试删除）。
set -uo pipefail

BASE="${1:-}"
if [[ -z "$BASE" ]]; then
  echo "用法: $0 <base_url> [--admin-token TOKEN] [--write]" >&2
  exit 2
fi
BASE="${BASE%/}"
shift || true

ADMIN_TOKEN=""
DO_WRITE=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --admin-token) ADMIN_TOKEN="${2:-}"; shift 2 ;;
    --write) DO_WRITE=1; shift ;;
    *) echo "未知参数: $1" >&2; exit 2 ;;
  esac
done

pass=0
fail=0
skip=0

ok()   { printf '  \033[32mPASS\033[0m %s\n' "$1"; pass=$((pass + 1)); }
bad()  { printf '  \033[31mFAIL\033[0m %s\n' "$1"; fail=$((fail + 1)); }
miss() { printf '  \033[33mSKIP\033[0m %s\n' "$1"; skip=$((skip + 1)); }

# status URL [curl args...] → 打印 http code，body 落到 $TMP/body
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

code_of() {
  local url="$1"; shift
  curl -sS -m 20 -o "$TMP/body" -w '%{http_code}' "$@" "$url" 2>"$TMP/err" || echo "000"
}

echo "== 反馈路由自检：$BASE"

code="$(code_of "$BASE/v1/health")"
if [[ "$code" == "200" ]]; then ok "GET /v1/health → 200"; else bad "GET /v1/health → $code（容器没起或 nginx 前缀不对）"; fi

code="$(code_of "$BASE/v1/feedback/policy")"
if [[ "$code" == "200" ]]; then
  ok "GET /v1/feedback/policy → 200"
  policy_keys="$(JSON="$TMP/body" python3 - <<'PY'
import json, os
d = json.load(open(os.environ["JSON"]))
need = ("retention_days", "max_body_chars", "min_body_chars", "max_attachments", "max_attachment_bytes", "categories", "notice")
print(" ".join(k for k in need if k not in d))
PY
)"
  if [[ -z "$policy_keys" ]]; then ok "policy 字段齐全"; else bad "policy 缺字段: $policy_keys"; fi
else
  bad "GET /v1/feedback/policy → $code（反馈路由未挂载，这就是 404 的来源）"
fi

code="$(code_of "$BASE/v1/feedback/public?limit=1")"
[[ "$code" == "200" ]] && ok "GET /v1/feedback/public → 200" || bad "GET /v1/feedback/public → $code"

code="$(code_of "$BASE/v1/feedback/announcements")"
[[ "$code" == "200" ]] && ok "GET /v1/feedback/announcements → 200" || bad "GET /v1/feedback/announcements → $code"

# 非法提交必须被拒，且不能落库；用来证明路由真的在跑，而不是被 nginx 兜住
code="$(code_of "$BASE/v1/feedback" -X POST -H 'Content-Type: application/json' -d '{}')"
[[ "$code" == "422" ]] && ok "POST /v1/feedback 空体 → 422（校验生效）" || bad "POST /v1/feedback 空体 → $code（期望 422）"

# 管理端鉴权
code="$(code_of "$BASE/admin/api/feedback?limit=1")"
case "$code" in
  401) ok "GET /admin/api/feedback 无令牌 → 401" ;;
  403) miss "GET /admin/api/feedback → 403（TELEMETRY_ADMIN_TOKEN 未配置）" ;;
  *)   bad "GET /admin/api/feedback 无令牌 → $code（期望 401）" ;;
esac

if [[ -n "$ADMIN_TOKEN" ]]; then
  code="$(code_of "$BASE/admin/api/feedback?limit=1" -H "Authorization: Bearer $ADMIN_TOKEN")"
  if [[ "$code" == "200" ]]; then
    ok "管理员列表 → 200"
    has_stats="$(JSON="$TMP/body" python3 - <<'PY'
import json, os
d = json.load(open(os.environ["JSON"]))
print("yes" if isinstance(d.get("items"), list) and isinstance(d.get("stats"), dict) else "no")
PY
)"
    [[ "$has_stats" == "yes" ]] && ok "管理员列表带 items + stats" || bad "管理员列表缺 items/stats"
  else
    bad "管理员列表 → $code（令牌错误或未配置）"
  fi
fi

if [[ "$DO_WRITE" == "1" ]]; then
  echo "-- 写入闭环（会创建并删除一条测试反馈）"
  code="$(code_of "$BASE/v1/feedback" -X POST -H 'Content-Type: application/json' \
    -d '{"category":"other","body":"deploy self-check 部署自检，可删除","app_version":"0.0.0","sdk_major":34,"visibility":"private"}')"
  if [[ "$code" != "201" ]]; then
    bad "提交测试反馈 → $code（限流或校验失败，body: $(head -c 200 "$TMP/body")）"
  else
    ok "提交测试反馈 → 201"
    pid="$(JSON="$TMP/body" python3 -c 'import json,os;print(json.load(open(os.environ["JSON"]))["public_id"])')"
    tok="$(JSON="$TMP/body" python3 -c 'import json,os;print(json.load(open(os.environ["JSON"]))["query_token"])')"

    code="$(code_of "$BASE/v1/feedback/public?limit=50&q=$pid")"
    if [[ "$code" == "200" ]]; then
      leaked="$(JSON="$TMP/body" PID="$pid" python3 - <<'PY'
import json, os
d = json.load(open(os.environ["JSON"]))
print("yes" if any(i.get("public_id") == os.environ["PID"] for i in d.get("items", [])) else "no")
PY
)"
      [[ "$leaked" == "no" ]] && ok "私密反馈不出现在公开流" || bad "私密反馈出现在公开流（隐私回归）"
    else
      bad "公开流查询 → $code"
    fi

    code="$(code_of "$BASE/v1/feedback/$pid" -H "X-Feedback-Token: $tok")"
    [[ "$code" == "200" ]] && ok "凭凭证查详情 → 200" || bad "凭凭证查详情 → $code"

    code="$(code_of "$BASE/v1/feedback/$pid" -H 'X-Feedback-Token: wrong-token-000000')"
    case "$code" in
      401|403|404) ok "错凭证查详情 → $code（存在性不泄露）" ;;
      *) bad "错凭证查详情 → $code（期望 401/403/404）" ;;
    esac

    code="$(code_of "$BASE/v1/feedback/$pid/delete" -X POST -H "X-Feedback-Token: $tok")"
    [[ "$code" == "204" ]] && ok "删除 → 204" || bad "删除 → $code"

    code="$(code_of "$BASE/v1/feedback/$pid" -H "X-Feedback-Token: $tok")"
    [[ "$code" == "404" ]] && ok "删除后详情 → 404" || bad "删除后详情 → $code（期望 404）"
  fi
fi

echo "== 结果：PASS $pass / FAIL $fail / SKIP $skip"
[[ "$fail" -eq 0 ]]
