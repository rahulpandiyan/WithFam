#!/bin/bash
# Pause the pilot without touching the separate Firebase relay or its credentials.
set -eu
cd /opt/withfam-live
cat >/etc/nginx/conf.d/withfam-live.conf <<'CONF'
server {
 listen 443 ssl;
 server_name withfam-live.test;
 ssl_certificate /opt/withfam-live/live.crt;
 ssl_certificate_key /opt/withfam-live/live.key;
 access_log off;
 return 410;
}
CONF
nginx -t
systemctl reload nginx
systemctl disable --now withfam-live.service
# Apply the usual 15-minute expiry once more after the last possible write.
systemd-run --on-active=17min --uid=withfamlive /usr/bin/psql -d withfam_live -c 'DELETE FROM live_pin WHERE fixed < (extract(epoch from now()) - 900) * 1000'
systemctl is-active withfam-relay.service
curl --fail --silent http://127.0.0.1:8082/v1/push/health
