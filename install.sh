#!/bin/sh
# Driftwatch setup: compile, generate local config, seed the demo estate.
# POSIX sh: safe to run as `sh install.sh`. Never starts the HTTP server.
set -eu
cd "$(dirname "$0")"

# The database and the generated session key live here; H2 does not create the directory itself.
mkdir -p data

# First run: materialise the local configuration from the committed example.
if [ ! -f .env ]; then
  cp .env.example .env
  # generate per-install secrets (auto-added by cenius)
  _cenius_gen() { openssl rand -hex 32 2>/dev/null || (head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n'); }
  for _k in SESSION_SECRET; do
    if grep -qiE "^${_k}=(<.*>|change[-_]?me.*|your[-_]secret|replace[-_]?me.*|[[:space:]]*)$" .env 2>/dev/null; then
      sed -i "s|^${_k}=.*|${_k}=$(_cenius_gen)|" .env; fi
  done
  echo "created .env from .env.example"
fi

# SESSION_SECRET: generate a real 32-byte key into .env when none is configured. Idempotent — an
# existing non-empty value is left untouched, so re-running setup never invalidates sessions.
current_secret=$(sed -n 's/^SESSION_SECRET=//p' .env | tail -n 1)
if [ -z "$current_secret" ]; then
  generated=$(od -An -tx1 -N32 /dev/urandom | tr -d ' \n')
  if grep -q '^SESSION_SECRET=' .env; then
    sed -i "s/^SESSION_SECRET=.*/SESSION_SECRET=$generated/" .env
  else
    printf 'SESSION_SECRET=%s\n' "$generated" >> .env
  fi
  echo "generated SESSION_SECRET into .env (32 bytes)"
fi

echo "==> compiling (Gradle wrapper, project-level dependencies only)"
sh gradlew classes --console=plain -q

echo "==> seeding the demo estate (idempotent; no HTTP port is bound)"
DRIFTWATCH_SEED_ONLY=1 sh gradlew run --console=plain -q

echo ""
echo "Setup complete."
echo "Start the server with:  sh gradlew run --console=plain"
echo "Then open http://localhost:8080 and sign in with cenius@cenius.ai / cenius"
