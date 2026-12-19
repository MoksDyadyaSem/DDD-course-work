#!/usr/bin/env bash
# Create local .env.fastfood once. Existing configuration is never overwritten.
# Generated passwords are not printed.

set -euo pipefail

umask 077

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$ROOT/.env.fastfood"

if [[ -e "$ENV_FILE" ]]; then
  echo "Файл .env.fastfood уже существует. Повторная генерация запрещена, чтобы не потерять пароли уже созданных томов." >&2
  exit 1
fi

if ! command -v openssl >/dev/null 2>&1; then
  echo "Нужен openssl, чтобы однократно создать локальные пароли." >&2
  exit 1
fi

postgres_password="$(openssl rand -hex 24)"
clickhouse_password="$(openssl rand -hex 24)"

if [[ -z "$postgres_password" || -z "$clickhouse_password" ]]; then
  echo "Не удалось создать локальные пароли." >&2
  exit 1
fi

tmp_file="$(mktemp "$ROOT/.env.fastfood.tmp.XXXXXX")"
cleanup() {
  rm -f "$tmp_file"
}
trap cleanup EXIT

cat > "$tmp_file" <<EOF
# Local FastFood configuration. Do not commit this file.
POSTGRES_USER=fastfood
POSTGRES_DB=fastfood
POSTGRES_PASSWORD=${postgres_password}
POSTGRES_PORT=5432
CLICKHOUSE_USER=fastfood
CLICKHOUSE_DB=fastfood
CLICKHOUSE_PASSWORD=${clickhouse_password}
CLICKHOUSE_HTTP_PORT=8123
DB_USER=fastfood
DB_PASSWORD=${postgres_password}
JDBC_URL=jdbc:postgresql://127.0.0.1:5432/fastfood
CLICKHOUSE_URL=jdbc:clickhouse://127.0.0.1:8123/fastfood
FASTFOOD_CLICKHOUSE_ENABLED=true
SPRING_PROFILES_ACTIVE=postgres
SERVER_PORT=43873
EOF

mv "$tmp_file" "$ENV_FILE"
trap - EXIT

echo "Создан локальный файл .env.fastfood с правами только для владельца."
echo "Пароли записаны в этот файл и в терминал не выводятся."
echo "Дальше: ./scripts/start-local.sh"
