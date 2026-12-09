#!/bin/sh
# Đẩy mã lên máy expsolution và chạy lại container. .env và data/ trên máy chủ giữ nguyên.
set -e
cd "$(dirname "$0")/.."
rsync -az --delete --exclude .env --exclude data --exclude node_modules ./ expsolution:~/expanda-token/
ssh expsolution 'cd ~/expanda-token && mkdir -p data && docker compose up -d --build && sleep 2 && docker compose logs --tail 5'
