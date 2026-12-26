#!/usr/bin/env bash
# Apaga o cluster local e os seus dados. Os certificados e passwords de teste ficam em certs/.
docker rm -f -v aisafe-k3s
