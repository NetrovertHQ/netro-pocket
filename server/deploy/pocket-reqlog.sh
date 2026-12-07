#!/bin/bash
# /usr/local/sbin/pocket-reqlog on [hours] | off | status | expire     Temporary, privacy-light request log for the Netro Pocket API.
SNIP=/etc/nginx/snippets/pocket-reqlog.conf; LOG=/var/log/nginx/pocket-requests.log; STAMP=/var/lib/pocket-reqlog.until
reload(){ nginx -t >/dev/null 2>&1 && systemctl reload nginx || { echo "nginx -t failed, not reloaded"; exit 1; }; }
case "$1" in
  on) H=${2:-48}; echo "access_log $LOG pocketlog;" > $SNIP; echo $(( $(date +%s) + H*3600 )) > $STAMP; reload; echo "request log ON for ${H}h -> $LOG";;
  off) : > $SNIP; rm -f $STAMP; reload; echo "request log OFF (file kept: $LOG)";;
  expire) [ -s $STAMP ] && [ "$(date +%s)" -ge "$(cat $STAMP)" ] && "$0" off; find /var/log/nginx -name 'pocket-requests.log*' -mtime +7 -delete 2>/dev/null;;
  status) if [ -s $SNIP ]; then echo "ON until $(date -d @$(cat $STAMP))"; else echo OFF; fi; [ -f $LOG ] && wc -l $LOG;;
  *) echo "usage: pocket-reqlog on [hours]|off|status"; exit 2;;
esac
