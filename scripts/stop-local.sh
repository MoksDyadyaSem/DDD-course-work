#!/usr/bin/env bash
# Stop local database containers. Named volumes and existing data stay in place.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=lib-local-env.sh
source "$ROOT/scripts/lib-local-env.sh"

cd "$ROOT"

if ! command -v docker >/dev/null 2>&1; then
  echo "Docker не найден. Если Java-процесс ещё работает, остановите его через Ctrl+C." >&2
  exit 1
fi

fastfood_load_env
fastfood_compose stop

echo "Контейнеры PostgreSQL и ClickHouse остановлены. Тома с данными сохранены."
echo "Java-процесс, если он ещё запущен в другом терминале, остановите через Ctrl+C."
