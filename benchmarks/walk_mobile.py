"""Generate ten disposable, calibrated JPEG fixtures for WalkIntegrationTest."""

from pathlib import Path

import cv2
import numpy as np


def main():
    directory = Path(__file__).resolve().parents[1] / "android/app/build/walk-smoke"
    directory.mkdir(exist_ok=True, parents=True)
    for i in range(10):
        # Azimuth, pitch and roll are zero. Door centre at (2,0), size 0.9 x 2.1 m.
        scale = 540 / 2.8
        camera_x = 1.55 + i * 0.10
        x = round(300 + scale * (1.55 - camera_x))
        y = round(400 - scale * 0.75)
        image = np.full((800, 600, 3), 255, np.uint8)
        image[y : y + round(scale * 2.1), x : x + round(scale * 0.90)] = 48
        if not cv2.imwrite(str(directory / f"f{i}.jpg"), image):
            raise OSError("Could not write JPEG")


if __name__ == "__main__":
    main()
