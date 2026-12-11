# Sounds in each format

One second of a 440 Hz tone, mono, in each of the common formats scripts and games play sounds in, each a container
and decoder of `scripts/build-ffmpeg.sh`'s lists, and two seconds as an HLS stream (`radio.m3u8`). `android_smoke.py`
plays each `tone.*` on the emulator, and streams `tone.mp3` over HTTPS and `radio.m3u8` over HTTP, so that a decoder,
container or protocol left out of the APK's FFmpeg fails there.
Made with ffmpeg (with libmp3lame, libvorbis and libopus), as a new one is:

```sh
tone="-f lavfi -i sine=frequency=440:sample_rate=8000:duration=1 -ac 1 -map_metadata -1 -fflags +bitexact -flags:a +bitexact"
ffmpeg $tone -c:a pcm_s16le tone.wav
ffmpeg $tone -c:a pcm_s16be tone.aiff
ffmpeg $tone -c:a flac tone.flac
tone=${tone/8000/22050}
ffmpeg $tone -c:a libmp3lame -b:a 32k tone.mp3
ffmpeg $tone -c:a libvorbis -q:a 0 tone.ogg
ffmpeg $tone -c:a aac -b:a 32k tone.m4a
ffmpeg $tone -c:a wmav2 -b:a 32k tone.wma
tone=${tone/22050/48000}
ffmpeg $tone -c:a libopus -b:a 16k tone.opus
ffmpeg $tone -c:a libopus -b:a 16k tone.webm
tone=${tone/48000/22050}
ffmpeg ${tone/duration=1/duration=2} -c:a aac -b:a 32k -f hls -hls_time 2 -hls_list_size 0 -hls_playlist_type vod \
    -hls_segment_filename 'radio%d.ts' radio.m3u8
```
