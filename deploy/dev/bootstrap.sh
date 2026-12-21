#!/usr/bin/env bash
# Gwangsan-Dev VM 최초 1회 세팅: /opt/gwangsan 에 compose + env 파일을 만들고 DB/Redis 를 띄운다.
# 다시 실행해도 안전하다: 이미 있는 env 파일은 덮어쓰지 않는다(시크릿 보존).
#   sudo bash deploy/dev/bootstrap.sh
# 외부 키(AWS S3, SMS)는 CHANGE_ME 로 남는다. /opt/gwangsan/api.env 에서 직접 채운 뒤 앱을 재배포한다.
set -euo pipefail

dir=/opt/gwangsan
here=$(cd "$(dirname "$0")" && pwd)
install -d -m 750 -o ubuntu -g ubuntu "$dir"
install -m 640 -o ubuntu -g ubuntu "$here/compose.yaml" "$dir/compose.yaml"
install -m 644 -o ubuntu -g ubuntu "$here/Caddyfile" "$dir/Caddyfile"

secret() { openssl rand -hex 32; }

# 없을 때만 만든다. umask 077 로 본인만 읽게.
write_once() {
  local file=$dir/$1
  if [[ -f "$file" ]]; then echo "keep $file"; return; fi
  (umask 077; cat > "$file")
  chown ubuntu:ubuntu "$file"
  echo "created $file"
}

db_password=$(secret)
jwt_access=$(secret)
internal=$(secret)
# 이미 db.env 가 있으면 그 비밀번호를 재사용해 api.env 와 어긋나지 않게 한다.
[[ -f $dir/db.env ]] && db_password=$(sed -n 's/^MARIADB_PASSWORD=//p' "$dir/db.env")
[[ -f $dir/api.env ]] && jwt_access=$(sed -n 's/^JWT_ACCESS_SECRET=//p' "$dir/api.env")
[[ -f $dir/api.env ]] && internal=$(sed -n 's/^CHATTING_SERVER_INTERNAL_SECRET=//p' "$dir/api.env")

write_once db.env <<EOF
MARIADB_DATABASE=gwangsan_db
MARIADB_USER=gwangsan
MARIADB_PASSWORD=$db_password
MARIADB_ROOT_PASSWORD=$(secret)
TZ=Asia/Seoul
EOF

write_once api.env <<EOF
RDB_HOST=mariadb
RDB_PORT=3306
RDB_SCHEMA=gwangsan_db
DB_USER=gwangsan
DB_PASSWORD=$db_password
REDIS_HOST=redis
REDIS_PORT=6379
JWT_ACCESS_SECRET=$jwt_access
JWT_REFRESH_SECRET=$(secret)
CHATTING_SERVER_URL=http://gwangsan-chat:3000
CHATTING_SERVER_INTERNAL_SECRET=$internal
CORS_ALLOWED_ORIGINS=http://localhost:3000
AWS_ACCESS_KEY=CHANGE_ME
AWS_SECRET_KEY=CHANGE_ME
AWS_STATIC=ap-northeast-2
AWS_BUCKET=CHANGE_ME
SMS_API_KEY=CHANGE_ME
SMS_API_SECRET=CHANGE_ME
SMS_FROM_NUMBER=CHANGE_ME
EOF

write_once chat.env <<EOF
PORT=3000
SPRING_SERVER_URL=http://gwangsan-api:8080
REDIS_HOST=redis
REDIS_PORT=6379
JWT_ACCESS_SECRET=$jwt_access
INTERNAL_API_SECRET=$internal
EOF

cd "$dir"
docker compose up -d
docker compose ps
