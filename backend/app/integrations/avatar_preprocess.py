"""Server-side cutout and deterministic face placement for THA3. No private files."""
import argparse
from io import BytesIO
import os
from pathlib import Path
import sys

from PIL import Image


PREPARE_EXIT_CODES = {
    'PREPARE_SOURCE_INVALID': 21,
    'PREPARE_NO_FACE': 22,
    'PREPARE_MULTIPLE_FACES': 23,
    'PREPARE_FACE_PLACEMENT_INVALID': 24,
    'PREPARE_CUTOUT_INVALID': 25,
    'PREPARE_RUNTIME_FAILED': 26,
}


class PreparationError(ValueError):
    def __init__(self, code):
        self.code = code
        super().__init__(code)


def place_face(image, face):
    x, y, width, height = map(float, face)
    if min(width, height) < 24 or x < 0 or y < 0 or x + width > image.width or y + height > image.height:
        raise PreparationError('PREPARE_FACE_PLACEMENT_INVALID')
    scale = 106.0 / max(width, height)
    if image.width * scale > 4096 or image.height * scale > 4096:
        raise PreparationError('PREPARE_FACE_PLACEMENT_INVALID')
    resized = image.resize((max(1, round(image.width * scale)), max(1, round(image.height * scale))), Image.Resampling.LANCZOS)
    left = round(256 - (x + width / 2) * scale)
    top = round(142 - (y + height / 2) * scale)
    canvas = Image.new('RGBA', (512, 512))
    canvas.paste(resized, (left, top))
    alpha = canvas.getchannel('A')
    low, high = alpha.getextrema()
    if low > 8 or high < 247:
        raise PreparationError('PREPARE_CUTOUT_INVALID')
    if (low, high) != (0, 255):
        canvas.putalpha(alpha.point([(max(0, min(high, value) - low) * 255) // (high - low)
                                     for value in range(256)]))
    out = BytesIO(); canvas.save(out, format='PNG')
    return out.getvalue()


def detect_face(rgb, cascade_path, model_dir):
    import cv2
    import numpy as np

    gray = cv2.cvtColor(np.asarray(rgb), cv2.COLOR_RGB2GRAY)
    frontal = Path(cv2.data.haarcascades) / 'haarcascade_frontalface_alt2.xml'
    # Flat shading is kept for the original detectors. Contrast correction is a fallback.
    for path, pixels, minimum in ((Path(cascade_path), gray, 40), (frontal, gray, 64),
            (frontal, cv2.createCLAHE(clipLimit=2.0).apply(gray), 64)):
        # Reading model bytes in Python also works from non-ASCII Windows deployment paths.
        cascade = cv2.FileStorage(path.read_text(encoding='utf-8'), cv2.FILE_STORAGE_READ | cv2.FILE_STORAGE_MEMORY)
        try:
            detector = cv2.CascadeClassifier()
            detector.read(cascade.getFirstTopLevelNode())
        finally:
            cascade.release()
        faces = detector.detectMultiScale(pixels, scaleFactor=1.05, minNeighbors=5, minSize=(minimum, minimum))
        if len(faces) > 1:
            raise PreparationError('PREPARE_MULTIPLE_FACES')
        if len(faces) == 1:
            return faces[0]

    yunet = Path(model_dir) / 'face_detection_yunet_2023mar.onnx'
    if yunet.is_file():
        reduced = rgb.copy()
        reduced.thumbnail((640, 640), Image.Resampling.LANCZOS)
        detector = cv2.FaceDetectorYN.create('onnx', yunet.read_bytes(), b'', reduced.size, 0.85)
        _, faces = detector.detect(cv2.cvtColor(np.asarray(reduced), cv2.COLOR_RGB2BGR))
        if faces is not None and len(faces) > 1:
            raise PreparationError('PREPARE_MULTIPLE_FACES')
        if faces is not None and len(faces) == 1:
            x, y, width, height = map(float, faces[0][:4])
            scale_x, scale_y = rgb.width / reduced.width, rgb.height / reduced.height
            left, top = max(0, x * scale_x), max(0, y * scale_y)
            right, bottom = min(rgb.width, (x + width) * scale_x), min(rgb.height, (y + height) * scale_y)
            return left, top, right - left, bottom - top
    raise PreparationError('PREPARE_NO_FACE')


def prepare(data, cascade_path, model_dir):
    from rembg import new_session, remove

    weights = (Path(model_dir) / 'u2netp.onnx', Path(model_dir) / 'models/u2netp/u2netp.onnx')
    if not Path(cascade_path).is_file() or not any(path.is_file() for path in weights):
        raise PreparationError('PREPARE_RUNTIME_FAILED')
    os.environ['U2NET_HOME'] = str(Path(model_dir).resolve())
    try:
        with Image.open(BytesIO(data), formats=['PNG', 'JPEG', 'WEBP']) as image:
            if image.width * image.height > 4194304 or getattr(image, 'n_frames', 1) != 1:
                raise PreparationError('PREPARE_SOURCE_INVALID')
            image.load()
            image.thumbnail((1024, 1024), Image.Resampling.LANCZOS)
            background = Image.new('RGBA', image.size, 'white')
            background.alpha_composite(image.convert('RGBA'))
            rgb = background.convert('RGB')
    except (OSError, Image.DecompressionBombError) as error:
        raise PreparationError('PREPARE_SOURCE_INVALID') from error
    face = detect_face(rgb, cascade_path, model_dir)
    try:
        cutout = remove(rgb, session=new_session('u2netp', providers=['CPUExecutionProvider']))
    except Exception as error:
        raise PreparationError('PREPARE_CUTOUT_INVALID') from error
    return place_face(cutout.convert('RGBA'), face)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cascade', required=True, type=Path)
    parser.add_argument('--models', required=True, type=Path)
    args = parser.parse_args()
    data = sys.stdin.buffer.read(16 * 1024 * 1024 + 1)
    try:
        if len(data) > 16 * 1024 * 1024:
            raise PreparationError('PREPARE_SOURCE_INVALID')
        sys.stdout.buffer.write(prepare(data, args.cascade, args.models))
    except PreparationError as error:
        raise SystemExit(PREPARE_EXIT_CODES[error.code]) from None
    except Exception:
        raise SystemExit(PREPARE_EXIT_CODES['PREPARE_RUNTIME_FAILED']) from None


if __name__ == '__main__':
    main()
