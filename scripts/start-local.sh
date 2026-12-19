#!/usr/bin/env bash
# Start PostgreSQL and ClickHouse, then run the single FastFood Java process.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=lib-local-env.sh
source "$ROOT/scripts/lib-local-env.sh"

cd "$ROOT"

if ! command -v docker >/dev/null 2>&1; then
  echo "Нужен Docker Desktop с командой docker compose. На этой машине Docker не найден." >&2
  exit 1
fi

if ! docker compose version >/dev/null 2>&1; then
  echo "Нужна команда docker compose из Docker Desktop." >&2
  exit 1
fi

if [[ ! -x "$ROOT/mvnw" ]]; then
  echo "Не найден исполняемый ./mvnw в корне репозитория." >&2
  exit 1
fi

fastfood_load_env

fastfood_require_nonempty POSTGRES_PASSWORD
fastfood_require_nonempty CLICKHOUSE_PASSWORD
fastfood_require_nonempty POSTGRES_USER
fastfood_require_nonempty POSTGRES_DB
fastfood_require_nonempty CLICKHOUSE_USER
fastfood_require_nonempty CLICKHOUSE_DB

postgres_port="${POSTGRES_PORT:-5432}"
clickhouse_port="${CLICKHOUSE_HTTP_PORT:-8123}"
server_port="${SERVER_PORT:-43873}"

export SPRING_PROFILES_ACTIVE=postgres
export JDBC_URL="jdbc:postgresql://127.0.0.1:${postgres_port}/${POSTGRES_DB}"
export DB_USER="${DB_USER:-$POSTGRES_USER}"
export DB_PASSWORD="${DB_PASSWORD:-$POSTGRES_PASSWORD}"
export FASTFOOD_CLICKHOUSE_ENABLED=true
export CLICKHOUSE_URL="jdbc:clickhouse://127.0.0.1:${clickhouse_port}/${CLICKHOUSE_DB}"
export CLICKHOUSE_USER
export CLICKHOUSE_PASSWORD
export SERVER_PORT="$server_port"

echo "Поднимаются только две локальные базы: PostgreSQL и ClickHouse."
echo "Приложение остаётся одним Java-процессом и стартует следом через ./mvnw spring-boot:run."

fastfood_compose up -d --wait

echo "Базы готовы. Веб-интерфейс после старта Java: http://127.0.0.1:${server_port}/"
echo "Остановка Java: Ctrl+C. Остановка баз без удаления данных: ./scripts/stop-local.sh"

exec ./mvnw spring-boot:run
