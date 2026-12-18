#!/usr/bin/env bash
# Rejoue la preuve qu'une règle JaCoCo de niveau classe fait échouer le build
# (capacité OpenSpec coverage-gates, docs/developer/adapter-coverage-gates.md).
#
# Les trois tests rejectsReverseProxyHttps* de NexusRestExposureGuardTest couvrent des branches de
# NexusRestTransportPolicy. Sans eux, le build du module REST DOIT échouer sur la règle CLASS de cette
# classe. Le script réussit seulement si le build échoue ET nomme la classe ; il échoue si le build passe
# (règle devenue inopérante) ou s'il échoue pour une autre raison.
#
# `clean` est obligatoire : le module REST ajoute ses données JaCoCo à target/jacoco.exec (append).
set -uo pipefail

cd "$(dirname "$0")/../.."

EXPECTED_RULE='Rule violated for class com.nexus.api.NexusRestTransportPolicy'
EXCLUDED_TESTS='!NexusRestExposureGuardTest#rejectsReverseProxyHttps*'
LOG="$(mktemp)"
trap 'rm -f "$LOG"' EXIT

echo "Build du module REST sans les tests ${EXCLUDED_TESTS#!}"
./mvnw -B -ntp -pl adapters/rest-quarkus -am clean verify \
  "-Dtest=${EXCLUDED_TESTS}" \
  -Dsurefire.failIfNoSpecifiedTests=false >"$LOG" 2>&1
status=$?

if [[ $status -eq 0 ]]; then
  tail -n 40 "$LOG"
  echo "::error::Régression attendue non détectée : le build du module REST a réussi sans les tests exclus,"\
    "la règle CLASS de NexusRestTransportPolicy est inopérante"
  exit 1
fi

if grep -F -q "$EXPECTED_RULE" "$LOG"; then
  grep -F "$EXPECTED_RULE" "$LOG" | head -n 3
  echo "Règle qui mord : le build a échoué sur la règle de classe attendue (code $status)."
  exit 0
fi

tail -n 80 "$LOG"
echo "::error::Le build a échoué (code $status) sans la ligne '$EXPECTED_RULE' : régression attendue non détectée"
exit 1
