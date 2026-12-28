#!/usr/bin/env python3
"""Records the packaged audition clip for every voice in VoicePacks.kt.

Needs: pip install sherpa-onnx==1.13.8 numpy soundfile, plus ffmpeg.
Run from the repository root: python3 tools/make_auditions.py [work-directory]
"""
import pathlib
import re
import subprocess
import sys
import tarfile
import urllib.request

import numpy as np
import sherpa_onnx
import soundfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
WORK = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/voicepacks")
OUT = ROOT / "app/src/main/assets/auditions"
SOURCE = (ROOT / "app/src/main/java/ai/sourcereader/app/voice/VoicePacks.kt").read_text()
RELEASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
LINES = {
    "en": "The sun slipped behind the hills, and the whole valley turned to gold.",
    "de": "Die Sonne sank hinter die Hügel, und das ganze Tal wurde zu Gold.",
    "fr": "Le soleil glissa derrière les collines, et toute la vallée devint d'or.",
    "es": "El sol se escondió tras las colinas, y todo el valle se volvió de oro.",
    "it": "Il sole scivolò dietro le colline, e tutta la valle diventò d'oro.",
    "pt": "O sol escorregou por trás das colinas, e todo o vale virou ouro.",
    "hi": "सूरज पहाड़ियों के पीछे छिप गया, और पूरी घाटी सुनहरी हो गई।",
}


def packs():
    kitten = [int(n) for n in re.findall(r"us\((\d+),", SOURCE.split("private val kittenVoices")[1].split(")\n\n")[0])]
    heads = list(re.finditer(r'"([\w-]+)", "[^"]*", "[^"]*", ModelFamily\.\w+, "([^"]+)"', SOURCE))
    for head, following in zip(heads, heads[1:] + [None]):
        body = SOURCE[head.end(): following.start() if following else SOURCE.index("single(", head.end())]
        speakers = kitten if "kittenVoices" in body else [int(n) for n in re.findall(r"(?:us|gb)\((\d+),", body)]
        yield head[1], head[2], speakers, "en"
    for archive, identifier, _, language in re.findall(r'single\("([^"]+)", "([^"]+)", "([^"]+)", "([^"]+)"', SOURCE):
        yield identifier, archive, [0], language[:2]


def load(folder):
    config = sherpa_onnx.OfflineTtsConfig()
    config.model.num_threads = 4
    family = "kitten" if "kitten" in folder.name else "kokoro" if "kokoro" in folder.name else "vits"
    model = getattr(config.model, family)
    model.model = str(next(folder.glob("*.onnx")))
    model.tokens = str(folder / "tokens.txt")
    model.data_dir = str(folder / "espeak-ng-data")
    if family != "vits":
        model.voices = str(folder / "voices.bin")
    return sherpa_onnx.OfflineTts(config)


OUT.mkdir(parents=True, exist_ok=True)
WORK.mkdir(parents=True, exist_ok=True)
for pack, archive, speakers, language in packs():
    folder = WORK / archive
    if not folder.is_dir():
        with urllib.request.urlopen(f"{RELEASE}{archive}.tar.bz2") as stream, tarfile.open(fileobj=stream, mode="r|bz2") as tar:
            tar.extractall(WORK, filter="data")
    engine = load(folder)
    for speaker in speakers:
        audio = engine.generate(LINES[language], sid=speaker, speed=1.0)
        samples = np.asarray(audio.samples, dtype=np.float32)
        voiced = np.abs(samples) > np.abs(samples).max() * 0.02
        samples = samples[max(0, voiced.argmax() - 600): len(samples) - voiced[::-1].argmax() + 1500]
        rms = np.sqrt(np.mean(samples[np.abs(samples) > 0.01] ** 2))
        samples = np.tanh(samples * (0.12 / rms))
        soundfile.write(WORK / "clip.wav", samples, audio.sample_rate)
        target = OUT / f"{pack}-{speaker}.ogg"
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", WORK / "clip.wav", "-c:a", "libopus", "-b:a", "28k", target], check=True)
        print(target.name, target.stat().st_size, f"{len(samples) / audio.sample_rate:.1f}s", flush=True)
