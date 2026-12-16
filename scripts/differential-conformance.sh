#!/usr/bin/env bash
# Diagnostic differential conformance run against system Lua interpreters.
#
# This script is intentionally non-blocking: missing interpreters, test
# failures and output differences are recorded as diagnostics and the script
# exits 0. It does not claim that Cobalt matches every Lua version.
#
# Usage:
#   scripts/differential-conformance.sh
#   LUA_BINARIES="lua5.3 lua" scripts/differential-conformance.sh
#
# Results are written under build/conformance by default.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${REPO_ROOT}" || exit 0

OUT_DIR="${CONFORMANCE_OUT_DIR:-build/conformance}"
SPEC_RUNNER="src/test/resources/spec/_run.lua"
COMPARE_DIR="src/test/resources/compare"
COMPARE_ERRORS_DIR="${COMPARE_DIR}/errors"

rm -rf "${OUT_DIR}"
mkdir -p "${OUT_DIR}" "${OUT_DIR}/work"

if [ ! -f "${SPEC_RUNNER}" ]; then
  echo "Spec runner not found: ${SPEC_RUNNER}" > "${OUT_DIR}/summary.txt"
  exit 0
fi

if [ -n "${LUA_BINARIES:-}" ]; then
  # shellcheck disable=SC2206
  CANDIDATES=(${LUA_BINARIES})
else
  CANDIDATES=(lua5.2 lua5.3 lua5.4 lua)
fi

SUMMARY="${OUT_DIR}/summary.txt"
: > "${SUMMARY}"
echo "Differential conformance diagnostics (non-blocking)" | tee -a "${SUMMARY}"
echo "Repository: ${REPO_ROOT}" | tee -a "${SUMMARY}"
echo "Date: $(date -u +%Y-%m-%dT%H:%M:%SZ)" | tee -a "${SUMMARY}"
echo | tee -a "${SUMMARY}"

FOUND=0
for lua in "${CANDIDATES[@]}"; do
  if ! command -v "${lua}" >/dev/null 2>&1; then
    echo "SKIP interpreter not found: ${lua}" | tee -a "${SUMMARY}"
    continue
  fi

  FOUND=$((FOUND + 1))
  label="$(echo "${lua}" | tr -c 'A-Za-z0-9._-' '_')"
  version_line="$("${lua}" -v 2>&1 | head -n 1)"
  echo "=== ${lua}: ${version_line} ===" | tee -a "${SUMMARY}"

  # 1. Lua spec test suite.
  spec_log="${OUT_DIR}/spec-${label}.log"
  (cd "${REPO_ROOT}" && "${lua}" "${SPEC_RUNNER}" --verbose) > "${spec_log}" 2>&1
  spec_status=$?
  spec_ran="$(grep -a 'Ran [0-9]* tests' "${spec_log}" | tail -n 1 | tr -d '\r')"
  echo "spec/_run.lua: exit=${spec_status}${spec_ran:+ ${spec_ran}}" | tee -a "${SUMMARY}"
  echo "  log: ${spec_log}" | tee -a "${SUMMARY}"

  # 2. Compare fixtures (main library fixtures).
  if [ -d "${COMPARE_DIR}" ]; then
    while IFS= read -r -d '' fixture; do
      name="$(basename "${fixture}" .lua)"
      expected="${COMPARE_DIR}/${name}.out"
      [ -f "${expected}" ] || continue

      work="${OUT_DIR}/work/${label}/libs/${name}"
      mkdir -p "${work}"
      actual="${OUT_DIR}/libs-${label}-${name}.actual"
      diff_file="${OUT_DIR}/libs-${label}-${name}.diff"
      (cd "${work}" && "${lua}" "${REPO_ROOT}/${fixture}") > "${actual}" 2>&1
      status=$?
      if diff -u "${expected}" "${actual}" > "${diff_file}" 2>&1; then
        result="match"
        rm -f "${diff_file}"
      else
        result="diff"
      fi
      echo "libs/${name}: exit=${status} ${result}" | tee -a "${SUMMARY}"
      if [ "${result}" = "diff" ]; then
        echo "  diff: ${diff_file}" | tee -a "${SUMMARY}"
      fi
    done < <(find "${COMPARE_DIR}" -maxdepth 1 -type f -name '*.lua' -print0 | sort -z)
  fi

  # 3. Compare error fixtures. Some use old package.path entries, so stage
  #    args.lua where both "require 'args'" and "require 'compare.errors.args'"
  #    can find it, along with the legacy test/lua/errors/ location.
  if [ -d "${COMPARE_ERRORS_DIR}" ]; then
    while IFS= read -r -d '' fixture; do
      name="$(basename "${fixture}" .lua)"
      [ "${name}" = "args" ] && continue
      expected="${COMPARE_ERRORS_DIR}/${name}.out"
      [ -f "${expected}" ] || continue

      work="${OUT_DIR}/work/${label}/errors/${name}"
      mkdir -p "${work}/compare/errors" "${work}/test/lua/errors"
      cp "${COMPARE_ERRORS_DIR}/args.lua" "${work}/args.lua"
      cp "${COMPARE_ERRORS_DIR}/args.lua" "${work}/compare/errors/args.lua"
      cp "${COMPARE_ERRORS_DIR}/args.lua" "${work}/test/lua/errors/args.lua"

      actual="${OUT_DIR}/errors-${label}-${name}.actual"
      diff_file="${OUT_DIR}/errors-${label}-${name}.diff"
      (cd "${work}" && "${lua}" "${REPO_ROOT}/${fixture}") > "${actual}" 2>&1
      status=$?
      if diff -u "${expected}" "${actual}" > "${diff_file}" 2>&1; then
        result="match"
        rm -f "${diff_file}"
      else
        result="diff"
      fi
      echo "errors/${name}: exit=${status} ${result}" | tee -a "${SUMMARY}"
      if [ "${result}" = "diff" ]; then
        echo "  diff: ${diff_file}" | tee -a "${SUMMARY}"
      fi
    done < <(find "${COMPARE_ERRORS_DIR}" -maxdepth 1 -type f -name '*.lua' -print0 | sort -z)
  fi

  echo | tee -a "${SUMMARY}"
done

if [ "${FOUND}" -eq 0 ]; then
  echo "No supported Lua interpreter (lua5.2, lua5.3, lua5.4, lua) was found." | tee -a "${SUMMARY}"
  echo "Skipping differential run; this is diagnostic and non-blocking." | tee -a "${SUMMARY}"
else
  echo "Completed diagnostic run for ${FOUND} interpreter(s)." | tee -a "${SUMMARY}"
  echo "Differences and nonzero test exits are expected and are not a merge gate." | tee -a "${SUMMARY}"
fi

exit 0
