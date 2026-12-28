#!/usr/bin/env python3
"""Compares highlight timings from RealVoiceTest with when a speech recogniser hears each word.

Usage: python3 tools/check_alignment.py <REAL_VOICE_OUT> <parakeet-tdt model directory>
Needs: pip install sherpa-onnx==1.13.8 numpy soundfile
"""
import difflib
import json
import pathlib
import re
import sys

import numpy as np
import sherpa_onnx
import soundfile

out, model = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
recogniser = sherpa_onnx.OfflineRecognizer.from_transducer(
    encoder=str(model / "encoder.int8.onnx"), decoder=str(model / "decoder.int8.onnx"), joiner=str(model / "joiner.int8.onnx"), tokens=str(model / "tokens.txt"), model_type="nemo_transducer", num_threads=4)


def bare(word):
    return re.sub(r"[^a-z0-9]", "", word.lower().replace("’", "'"))


errors, expected, matched = [], 0, 0
for index, line in enumerate((out / "timings.jsonl").read_text().splitlines()):
    entry = json.loads(line)
    audio, rate = soundfile.read(out / f"{index:03d}.wav", dtype="float32")
    stream = recogniser.create_stream()
    stream.accept_waveform(rate, audio)
    recogniser.decode_stream(stream)
    heard = []
    for token, at in zip(stream.result.tokens, stream.result.timestamps):
        if token.startswith((" ", "▁")) or not heard:
            heard.append([token, at])
        else:
            heard[-1][0] += token
    heard = [(bare(w), t) for w, t in heard if bare(w)]
    shown = [(bare(w), s / 1000) for w, s, _ in entry["words"]]
    expected += len(shown)
    drift = []
    for block in difflib.SequenceMatcher(None, [w for w, _ in shown], [w for w, _ in heard], autojunk=False).get_matching_blocks():
        for k in range(block.size):
            drift.append(shown[block.a + k][1] - heard[block.b + k][1])
    matched += len(drift)
    errors += drift
    print(f"{index:3d} {entry['voices']:<18} drift {np.mean(np.abs(drift)) * 1000 if drift else -1:4.0f} ms  {stream.result.text}")
errors = np.abs(np.array(errors)) * 1000
print(f"\n{matched}/{expected} words recognised as written. Highlight error: median {np.median(errors):.0f} ms, 90% within {np.percentile(errors, 90):.0f} ms, worst {errors.max():.0f} ms")
