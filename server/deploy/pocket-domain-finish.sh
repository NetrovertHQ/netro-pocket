#!/bin/bash
# Finish the pocket.netroverthq.com switch once DNS points at this server. Idempotent. Run by cron every 15 min (root).
# Gets the Let's Encrypt cert ONLY when A record == 96.30.198.115 (as seen by 8.8.8.8 and the authoritative GoDaddy servers),
# then enables the HTTPS server block after `nginx -t`. Removes its own cron job when done or after 14 days.
D=pocket.netroverthq.com; IP=96.30.198.115; LOG=/var/log/pocket-domain-finish.log; STAMP=/var/lib/pocket-domain-finish.failed
say(){ echo "$(date -u +%FT%TZ) $*" >> "$LOG"; }
done_cron(){ rm -f /etc/cron.d/pocket-domain; }
[ -e /etc/nginx/sites-enabled/pocket-domain-ssl ] && { say "already enabled"; done_cron; exit 0; }
START=/var/lib/pocket-domain-finish.start; [ -e "$START" ] || date +%s > "$START"
[ $(( $(date +%s) - $(cat "$START") )) -gt 1209600 ] && { say "gave up after 14 days"; done_cron; exit 0; }
A=$(dig +short A $D @8.8.8.8 | sort -u | tr '\n' ' '); AA=$(dig +short AAAA $D @8.8.8.8 | tr '\n' ' ')
AUTH=$(dig +short A $D @ns39.domaincontrol.com | sort -u | tr '\n' ' ')
if [ "$A" != "$IP " ] || [ "$AUTH" != "$IP " ] || [ -n "$AA" ]; then say "dns not ready (8.8.8.8='$A' auth='$AUTH' aaaa='$AA')"; exit 0; fi
[ -e "$STAMP" ] && [ $(( $(date +%s) - $(stat -c %Y "$STAMP") )) -lt 21600 ] && { say "backing off after a failed attempt"; exit 0; }
if [ ! -s /etc/letsencrypt/live/$D/fullchain.pem ]; then
  say "dns ok, requesting certificate"
  if ! certbot certonly --webroot -w /var/www/letsencrypt -d $D --key-type ecdsa --non-interactive --agree-tos >> "$LOG" 2>&1; then
    touch "$STAMP"; say "certbot failed, will retry in 6h"; exit 1
  fi
fi
install -m 644 /etc/nginx/pocket-domain-ssl.conf /etc/nginx/sites-available/pocket-domain-ssl
ln -sf /etc/nginx/sites-available/pocket-domain-ssl /etc/nginx/sites-enabled/pocket-domain-ssl
if nginx -t >> "$LOG" 2>&1; then systemctl reload nginx && say "https enabled for $D" && done_cron
else rm -f /etc/nginx/sites-enabled/pocket-domain-ssl; touch "$STAMP"; say "nginx -t failed, reverted"; exit 1; fi
