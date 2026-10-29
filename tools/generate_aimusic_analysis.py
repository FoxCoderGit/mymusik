from __future__ import annotations

import argparse
import json
import os
from concurrent.futures import ProcessPoolExecutor
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

import librosa
import numpy as np
import onnxruntime as ort

SAMPLE_RATE = 16_000
FRAME_SIZE = 512
HOP_SIZE = 256
MEL_BANDS = 96
PATCH_SIZE = 187
PATCH_HOP_FRAMES = 93
EMBEDDING_SIZE = 200
MAX_ANALYSIS_SECONDS = 75
EMBEDDING_VERSION = 2
SUPPORTED_EXTENSIONS = {".mp3", ".wav", ".flac", ".m4a", ".aac", ".ogg", ".opus"}
_ANALYZER: "AiMusicAnalyzer | None" = None


@dataclass(frozen=True)
class HeadConfig:
    session: ort.InferenceSession
    input_name: str
    output_name: str
    positive_index: int


class AiMusicAnalyzer:
    def __init__(self, models_dir: Path) -> None:
        providers = ["CPUExecutionProvider"]
        self.music_session = ort.InferenceSession(
            (models_dir / "msd-musicnn-1.onnx").read_bytes(),
            providers=providers,
        )
        self.relaxed_head = self._load_head(models_dir / "mood_relaxed-msd-musicnn-1.onnx", positive_index=1)
        self.happy_head = self._load_head(models_dir / "mood_happy-msd-musicnn-1.onnx", positive_index=0)
        self.party_head = self._load_head(models_dir / "mood_party-msd-musicnn-1.onnx", positive_index=1)
        self.music_input_meta = self.music_session.get_inputs()[0]
        self.music_input_name = self.music_input_meta.name
        self.music_output_name = self._detect_embedding_output_name(self.music_session)
        self.window = np.hanning(FRAME_SIZE).astype(np.float32)
        self.mel_filter = librosa.filters.mel(
            sr=SAMPLE_RATE,
            n_fft=FRAME_SIZE,
            n_mels=MEL_BANDS,
            htk=False,
            norm="slaney",
        ).astype(np.float32)

    def analyze_file(self, path: Path) -> dict:
        samples, _ = librosa.load(
            path.as_posix(),
            sr=SAMPLE_RATE,
            mono=True,
            duration=float(MAX_ANALYSIS_SECONDS),
        )
        samples = samples.astype(np.float32)
        if samples.size == 0:
            embedding = np.zeros(EMBEDDING_SIZE, dtype=np.float32)
        else:
            patches = self._create_patches(samples)
            accumulated = np.zeros(EMBEDDING_SIZE, dtype=np.float32)
            for patch in patches:
                accumulated += self._run_music_embedding(patch)
            accumulated /= max(len(patches), 1)
            accumulated = self._normalize(accumulated)
            embedding = accumulated

        return {
            "fileName": path.name,
            "title": path.stem,
            "embeddingVersion": EMBEDDING_VERSION,
            "embedding": [round(float(value), 6) for value in embedding.tolist()],
            "moodRelaxed": round(self._run_head(self.relaxed_head, embedding), 6),
            "moodHappy": round(self._run_head(self.happy_head, embedding), 6),
            "moodParty": round(self._run_head(self.party_head, embedding), 6),
            "rating": 0.0,
            "isFavorite": False,
        }

    def _load_head(self, model_path: Path, positive_index: int) -> HeadConfig:
        session = ort.InferenceSession(model_path.read_bytes(), providers=["CPUExecutionProvider"])
        input_name = session.get_inputs()[0].name
        output_name = session.get_outputs()[0].name
        return HeadConfig(
            session=session,
            input_name=input_name,
            output_name=output_name,
            positive_index=positive_index,
        )

    def _detect_embedding_output_name(self, session: ort.InferenceSession) -> str:
        for output in session.get_outputs():
            shape = [dim for dim in output.shape if isinstance(dim, int) and dim > 0]
            if shape and shape[-1] == EMBEDDING_SIZE:
                return output.name
        return session.get_outputs()[0].name

    def _run_music_embedding(self, patch: np.ndarray) -> np.ndarray:
        model_input = self._prepare_music_input(patch)
        output = self.music_session.run([self.music_output_name], {self.music_input_name: model_input})[0]
        values = np.asarray(output, dtype=np.float32).reshape(-1)
        if values.size < EMBEDDING_SIZE:
            padded = np.zeros(EMBEDDING_SIZE, dtype=np.float32)
            padded[: values.size] = values
            return padded
        return values[:EMBEDDING_SIZE]

    def _prepare_music_input(self, patch: np.ndarray) -> np.ndarray:
        shape = [dim for dim in self.music_input_meta.shape if isinstance(dim, int) and dim > 0]
        if len(shape) >= 4:
            return patch.reshape(1, 1, PATCH_SIZE, MEL_BANDS).astype(np.float32)
        if len(shape) in {2, 3}:
            return patch.reshape(1, PATCH_SIZE, MEL_BANDS).astype(np.float32)
        return patch.reshape(-1).astype(np.float32)

    def _run_head(self, config: HeadConfig, embedding: np.ndarray) -> float:
        input_meta = config.session.get_inputs()[0]
        positive_input = embedding.astype(np.float32)
        shape = [dim for dim in input_meta.shape if isinstance(dim, int) and dim > 0]
        if len(shape) >= 1:
            model_input = positive_input.reshape(1, -1)
        else:
            model_input = positive_input
        output = config.session.run([config.output_name], {config.input_name: model_input})[0]
        values = np.asarray(output, dtype=np.float32).reshape(-1)
        if values.size <= config.positive_index:
            return 0.0
        return float(np.clip(values[config.positive_index], 0.0, 1.0))

    def _create_patches(self, samples: np.ndarray) -> list[np.ndarray]:
        frames: list[np.ndarray] = []
        offset = 0
        while offset + FRAME_SIZE <= samples.size:
            frames.append(self._compute_log_mel_frame(samples[offset : offset + FRAME_SIZE]))
            offset += HOP_SIZE

        if not frames:
            padded = np.zeros(FRAME_SIZE, dtype=np.float32)
            copy_len = min(samples.size, FRAME_SIZE)
            start = max((FRAME_SIZE - copy_len) // 2, 0)
            padded[start : start + copy_len] = samples[:copy_len]
            frames.append(self._compute_log_mel_frame(padded))

        patches: list[np.ndarray] = []
        if len(frames) < PATCH_SIZE:
            extended = [frames[min(index, len(frames) - 1)] for index in range(PATCH_SIZE)]
            patches.append(np.stack(extended, axis=0).astype(np.float32))
            return patches

        patch_start = 0
        while patch_start + PATCH_SIZE <= len(frames):
            patches.append(np.stack(frames[patch_start : patch_start + PATCH_SIZE], axis=0).astype(np.float32))
            patch_start += PATCH_HOP_FRAMES

        if not patches:
            patches.append(np.stack(frames[:PATCH_SIZE], axis=0).astype(np.float32))
        return patches

    def _compute_log_mel_frame(self, frame: np.ndarray) -> np.ndarray:
        windowed = frame.astype(np.float32) * self.window
        half = FRAME_SIZE // 2
        zero_phased = np.concatenate((windowed[half:], windowed[:half]))
        spectrum = np.abs(np.fft.rfft(zero_phased, n=FRAME_SIZE)).astype(np.float32)
        mel = self.mel_filter @ spectrum
        return np.log10(1.0 + mel * 10_000.0).astype(np.float32)

    @staticmethod
    def _normalize(values: np.ndarray) -> np.ndarray:
        norm = np.linalg.norm(values)
        if norm <= 0:
            return values
        return values / norm


def collect_audio_files(input_dir: Path) -> list[Path]:
    return sorted(
        path
        for path in input_dir.rglob("*")
        if path.is_file() and path.suffix.lower() in SUPPORTED_EXTENSIONS
    )


def default_models_dir() -> Path:
    return Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "assets"


def default_music_dir() -> Path:
    return Path.home() / "Desktop" / "musik"


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Generate AiMusic analysis report for Android app import.")
    parser.add_argument("--input-dir", type=Path, default=default_music_dir())
    parser.add_argument("--output", type=Path, default=None)
    parser.add_argument("--models-dir", type=Path, default=default_models_dir())
    parser.add_argument("--workers", type=int, default=max(1, (os.cpu_count() or 2) - 1))
    return parser.parse_args()


def init_worker(models_dir: str) -> None:
    global _ANALYZER
    _ANALYZER = AiMusicAnalyzer(Path(models_dir))


def analyze_path(path_str: str) -> dict:
    if _ANALYZER is None:
        raise RuntimeError("Analyzer worker is not initialized")
    return _ANALYZER.analyze_file(Path(path_str))


def analyze_path_safe(path_str: str) -> dict:
    path = Path(path_str)
    try:
        result = analyze_path(path_str)
        return {
            "ok": True,
            "path": path.name,
            "result": result,
        }
    except Exception as exc:
        return {
            "ok": False,
            "path": path.name,
            "error": f"{type(exc).__name__}: {exc}",
        }


def main() -> None:
    args = parse_args()
    input_dir: Path = args.input_dir
    output_path: Path = args.output or (input_dir / "aimusic_analysis.json")
    models_dir: Path = args.models_dir

    if not input_dir.exists():
        raise SystemExit(f"Input folder not found: {input_dir}")
    if not models_dir.exists():
        raise SystemExit(f"Models folder not found: {models_dir}")

    files = collect_audio_files(input_dir)
    if not files:
        raise SystemExit(f"No audio files found in {input_dir}")

    report_tracks: list[dict] = []
    skipped_tracks: list[dict] = []
    workers = max(1, args.workers)

    if workers == 1:
        analyzer = AiMusicAnalyzer(models_dir)
        for index, path in enumerate(files, start=1):
            print(f"[{index}/{len(files)}] {path.name}")
            try:
                report_tracks.append(analyzer.analyze_file(path))
            except Exception as exc:
                skipped_tracks.append(
                    {
                        "fileName": path.name,
                        "error": f"{type(exc).__name__}: {exc}",
                    }
                )
                print(f"Skipping {path.name}: {type(exc).__name__}: {exc}")
    else:
        with ProcessPoolExecutor(
            max_workers=workers,
            initializer=init_worker,
            initargs=(str(models_dir),),
        ) as executor:
            for index, item in enumerate(executor.map(analyze_path_safe, map(str, files)), start=1):
                print(f"[{index}/{len(files)}] {item['path']}")
                if item["ok"]:
                    report_tracks.append(item["result"])
                else:
                    skipped_tracks.append(
                        {
                            "fileName": item["path"],
                            "error": item["error"],
                        }
                    )
                    print(f"Skipping {item['path']}: {item['error']}")

    report = {
        "format": "aimusic-analysis-v1",
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "embeddingVersion": EMBEDDING_VERSION,
        "tracks": report_tracks,
        "skipped": skipped_tracks,
    }

    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Saved report to {output_path}")


if __name__ == "__main__":
    main()
