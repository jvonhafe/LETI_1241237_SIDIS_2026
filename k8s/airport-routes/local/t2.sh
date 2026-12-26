#!/usr/bin/env bash
# Uso: ./t2.sh slots | ./t2.sh f3
set -euo pipefail
cd "$(dirname "$0")"
source ./env.sh
MQ_PASSWORD=$(sed -n 's/^MQ_PASSWORD=//p' certs/passwords.env) java -Dfile.encoding=UTF-8 T2Test.java "$1"
