#!/usr/bin/env bash
# Shared helpers for local FastFood scripts. Source this file; do not execute it.

fastfood_repo_root() {
  local here
  here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
  printf '%s\n' "$here"
}

fastfood_env_file() {
  printf '%s\n' "$(fastfood_repo_root)/.env.fastfood"
}

fastfood_require_env_file() {
  local env_file
  env_file="$(fastfood_env_file)"
  if [[ ! -f "$env_file" ]]; then
    echo "Нет файла .env.fastfood. Сначала выполните: ./scripts/init-local.sh" >&2
    return 1
  fi
}

# Accept only KEY=VALUE lines with a conservative character set.
# Then source the file with automatic export. Passwords are never printed.
fastfood_load_env() {
  local env_file line
  env_file="$(fastfood_env_file)"
  fastfood_require_env_file

  while IFS= read -r line || [[ -n "$line" ]]; do
    if [[ -z "$line" || "$line" =~ ^[[:space:]]*# ]]; then
      continue
    fi
    if [[ ! "$line" =~ ^[A-Za-z_][A-Za-z0-9_]*=[A-Za-z0-9_./:@+-]+$ ]]; then
      echo "Файл .env.fastfood содержит недопустимую строку. Пересоздайте конфигурацию только если файла ещё нет." >&2
      return 1
    fi
  done < "$env_file"

  set -a
  # shellcheck disable=SC1090
  source "$env_file"
  set +a
}

fastfood_require_nonempty() {
  local name="$1"
  if [[ -z "${!name:-}" ]]; then
    echo "В окружении нет обязательной переменной ${name}." >&2
    return 1
  fi
}

fastfood_compose() {
  local root
  root="$(fastfood_repo_root)"
  docker compose --env-file "$(fastfood_env_file)" -f "$root/compose.yaml" "$@"
}
