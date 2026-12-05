#!/bin/sh
set -eu

AUTH_CONF="/tmp/tracenest_basic_auth.conf"
HTPASSWD_FILE="/tmp/tracenest.htpasswd"

validate_safe_token() {
    var_name="$1"
    var_value="$2"
    if [ -n "${var_value}" ]; then
        case "${var_value}" in
            *[!A-Za-z0-9_-]*)
                echo "ERROR: ${var_name} may contain only letters, digits, '-' and '_'." >&2
                exit 1
                ;;
        esac
    fi
}

validate_safe_token "TRACENEST_ADMIN_API_KEY" "${TRACENEST_ADMIN_API_KEY:-}"
validate_safe_token "UI_BASIC_AUTH_USER" "${UI_BASIC_AUTH_USER:-}"

if [ -n "${UI_BASIC_AUTH_USER:-}" ] && [ -n "${UI_BASIC_AUTH_PASSWORD:-}" ]; then
    # Feed password via stdin (-i) so it never appears in process arguments
    printf '%s\n' "${UI_BASIC_AUTH_PASSWORD}" | htpasswd -ciB "${HTPASSWD_FILE}" "${UI_BASIC_AUTH_USER}" >/dev/null 2>&1
    cat > "${AUTH_CONF}" <<EOF
auth_basic "TraceNest";
auth_basic_user_file ${HTPASSWD_FILE};
EOF
else
    cat > "${AUTH_CONF}" <<EOF
auth_basic off;
EOF
fi
