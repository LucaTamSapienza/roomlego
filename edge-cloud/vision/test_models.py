import os

import numpy as np
import pytest

from models import CLASSES, Depth, Yolo
from test_app import scene

pytestmark = pytest.mark.skipif(
    os.getenv("ROOMLEGO_TEST_MODELS") != "1", reason="optional weights"
)


def test_models():
    image = scene()
    detector = Yolo()
    detections = detector(image)
    assert tuple(detector.world.model.names) == CLASSES
    print("Synthetic ground truth: door", detections)
    assert all(det.label in CLASSES for det in detections)
    depth = Depth()(image, detections)
    assert depth.shape == image.shape[:2]
    assert np.isfinite(depth).any() and np.nanmin(depth) > 0
