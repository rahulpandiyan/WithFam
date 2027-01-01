#!/bin/bash
set -eu
cd /opt/withfam-live
sudo -u postgres psql -v ON_ERROR_STOP=1 withfam_live <<'SQL'
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE TABLE IF NOT EXISTS live_pin (
 owner_id text, viewer_id text, grant_id uuid NOT NULL,
 position geography(Point,4326) NOT NULL, fixed bigint NOT NULL,
 accuracy double precision NOT NULL, speed double precision, heading double precision, travel text,
 PRIMARY KEY(owner_id,viewer_id)
);
GRANT SELECT,INSERT,UPDATE,DELETE ON live_pin TO withfamlive;
SQL
if ! test -f live.crt; then
 openssl req -x509 -newkey rsa:2048 -nodes -days 180 -keyout live.key -out live.crt -subj /CN=withfam-live.test -addext subjectAltName=DNS:withfam-live.test
fi
chmod 600 live.key
cat >/etc/systemd/system/withfam-live.service <<'UNIT'
[Unit]
After=network-online.target postgresql.service
[Service]
User=withfamlive
WorkingDirectory=/opt/withfam-live
ExecStart=/opt/withfam-live/venv/bin/python live.py
Restart=always
RestartSec=5
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
MemoryMax=160M
[Install]
WantedBy=multi-user.target
UNIT
cat >/etc/nginx/conf.d/withfam-live.conf <<'CONF'
server {
 listen 443 ssl;
 server_name withfam-live.test;
 ssl_certificate /opt/withfam-live/live.crt;
 ssl_certificate_key /opt/withfam-live/live.key;
 access_log off;
 client_max_body_size 8k;
 location /wf-live/ {
  proxy_pass http://127.0.0.1:8094;
  proxy_http_version 1.1;
  proxy_set_header Upgrade $http_upgrade;
  proxy_set_header Connection "upgrade";
  proxy_read_timeout 100s;
 }
}
CONF
nginx -t
systemctl daemon-reload
systemctl enable withfam-live
systemctl restart withfam-live
systemctl reload nginx
