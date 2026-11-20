#!/bin/sh
set -e
tmpdir=$(mktemp -d)
url='https://www.xiaohongshu.com/discovery/item/6afd630a000000002b039a45?xsec_token=CBibcASwgfccTxQSzeuL_laYuXlfQcC_ZVkdxiOXXsPJE%3D&xsec_source=app_share'
yt-dlp --cookies /app/data/ytdlp-cookies.txt --no-playlist --no-warnings \
  -f 'bv*+ba/b/best' --merge-output-format mp4 \
  -o "$tmpdir/media.%(ext)s" \
  --print 'after_move:%(title)s' \
  --print 'after_move:%(filepath)s' \
  "$url"
echo EXIT:$?
ls -la "$tmpdir"
rm -rf "$tmpdir"
