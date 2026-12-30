#!/bin/bash
# LibreOffice 26.2.7.3 for Linux, the same version as the phone's engine, driven through LibreOfficeKit from Python.
# Shows what a command, a tap or a key does and what a saved file keeps, with no phone. Needs Docker, about 2 GB of
# memory and 1 GB of disk. From this folder (in Git Bash prefix the docker lines with MSYS_NO_PATHCONV=1):
#   docker run -d --name folio-lok-probe --memory 2g --cpus 4 -v "<this folder>:/probe" debian:bookworm-slim tail -f /dev/null
#   docker exec folio-lok-probe bash /probe/setup.sh
#   docker exec -e SAL_USE_VCLPLUGIN=svp folio-lok-probe timeout 100 python3 -u /probe/word.py
#   (also sheet.py; slides.py xn; more.py word, more.py sheet, more.py slides; tabs.py)
#   docker rm -f folio-lok-probe
set -e
apt-get update -qq
apt-get install -y -qq --no-install-recommends curl ca-certificates python3 python3-pil python3-pip python3-lxml libxinerama1 \
  libdbus-1-3 libglib2.0-0 libcairo2 libcups2 libsm6 libice6 libxext6 libxrender1 libnss3 libxml2 libx11-xcb1 libxcb-shm0 \
  libgl1 libegl1 fontconfig fonts-crosextra-carlito fonts-liberation >/dev/null
pip install -q --break-system-packages python-docx openpyxl python-pptx 2>/dev/null
cd /opt
url=https://download.documentfoundation.org/libreoffice/stable/26.2.7/deb/x86_64/LibreOffice_26.2.7_Linux_x86-64_deb.tar.gz
curl -fL --no-progress-meter -o lo.tgz "$url"
curl -fsL "$url.sha256" | sed 's# .*#  lo.tgz#' | sha256sum -c
tar xzf lo.tgz
dpkg -i LibreOffice_*/DEBS/*.deb >/dev/null
rm -rf lo.tgz LibreOffice_*
curl -fsL -o /opt/LibreOfficeKit.h https://raw.githubusercontent.com/LibreOffice/core/libreoffice-26.2.7.3/include/LibreOfficeKit/LibreOfficeKit.h
python3 /probe/make.py
echo SETUP-DONE
