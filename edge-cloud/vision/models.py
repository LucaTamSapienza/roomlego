import os
from pathlib import Path

import cv2
import numpy as np

from geometry import Detection

WEIGHTS = Path(__file__).parent / "weights"
CLASSES = (
    "door",
    "window",
    "desk",
    "chair",
    "table",
    "sofa",
    "bed",
    "bookshelf",
    "cabinet",
    "person",
)


def load_world():
    os.environ["YOLO_AUTOINSTALL"] = "false"
    os.environ["YOLO_OFFLINE"] = "true"
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["YOLO_CONFIG_DIR"] = "/tmp"
    from ultralytics import YOLOWorld

    path = WEIGHTS / "yolov8s-worldv2.pt"
    if not path.is_file():
        raise FileNotFoundError(path)
    return YOLOWorld(path)


class Yolo:
    def __init__(self):
        import torch

        self.world = load_world()
        features = torch.load(
            WEIGHTS / "vocabulary.pt", weights_only=True, map_location="cpu"
        )
        if features["classes"] != CLASSES or features["tensor"].shape != (
            1,
            len(CLASSES),
            512,
        ):
            raise ValueError("Invalid vocabulary")
        self.world.model.txt_feats = features["tensor"]
        self.world.model.model[-1].nc = len(CLASSES)
        self.world.model.names = list(CLASSES)

    def __call__(self, image):
        try:
            result = self.world.predict(
                image, device="cpu", imgsz=640, conf=0.15, verbose=False, save=False
            )[0]
            return [
                Detection(CLASSES[int(c)], float(score), tuple(coords))
                for coords, score, c in zip(
                    result.boxes.xyxy.tolist(),
                    result.boxes.conf.tolist(),
                    result.boxes.cls.tolist(),
                )
            ]
        finally:
            # Ultralytics keeps the original arrays in the predictor's dataset and results.
            self.world.predictor = None


class Depth:
    """Offline metric depth experiment for the spike, independent of assisted geometry."""

    def __init__(self):
        from transformers import AutoImageProcessor, DepthAnythingForDepthEstimation

        path = WEIGHTS / "depth"
        self.processor = AutoImageProcessor.from_pretrained(
            path, local_files_only=True, use_fast=False
        )
        self.model = DepthAnythingForDepthEstimation.from_pretrained(
            path, local_files_only=True
        ).eval()

    def __call__(self, image, detections):
        import torch

        rgb = cv2.cvtColor(image, cv2.COLOR_BGR2RGB)
        with torch.inference_mode():
            output = self.model(**self.processor(images=rgb, return_tensors="pt"))
            depth = self.processor.post_process_depth_estimation(
                output, target_sizes=[image.shape[:2]]
            )[0]["predicted_depth"].numpy()
        for det in detections:
            if det.label not in ("door", "window"):
                x1, y1, x2, y2 = map(round, det.box)
                depth[max(0, y1) : y2, max(0, x1) : x2] = np.nan
        return depth
