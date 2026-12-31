import os
from pathlib import Path

import cv2
import numpy as np

from detections import reconcile
from geometry import Detection
from vocabulary import CLASSES, PROMPTS, STRUCTURE

WEIGHTS = Path(__file__).parent / "weights"
WEIGHT_FILE = "yolov8l-worldv2.pt"


def load_world():
    os.environ["YOLO_AUTOINSTALL"] = "false"
    os.environ["YOLO_OFFLINE"] = "true"
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["YOLO_CONFIG_DIR"] = "/tmp"
    from ultralytics import YOLOWorld

    path = WEIGHTS / WEIGHT_FILE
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
        if features.get("prompts") != PROMPTS or features.get("structure") != STRUCTURE:
            raise ValueError(
                "Vocabulary changed. Run prepare.py before starting Vision."
            )
        self.catalog = features["tensor"]
        self.openings = features["structure_tensor"]
        for tensor, names in ((self.catalog, CLASSES), (self.openings, STRUCTURE)):
            if tensor.shape != (1, len(names), 512) or not torch.isfinite(tensor).all():
                raise ValueError("Invalid vocabulary tensor")
        self._use(CLASSES, self.catalog)

    def _use(self, names, tensor):
        self.world.model.txt_feats = tensor
        self.world.model.model[-1].nc = len(names)
        self.world.model.names = list(names)

    def _predict(self, image, size, names, mirrored=False):
        result = self.world.predict(
            image, device="cpu", imgsz=size, conf=0.17, verbose=False, save=False
        )[0]
        boxes = []
        for coords, score, c in zip(
            result.boxes.xyxy.tolist(),
            result.boxes.conf.tolist(),
            result.boxes.cls.tolist(),
        ):
            label = names[int(c)]
            if mirrored:
                if label not in ("door", "window"):
                    continue
                x1, y1, x2, y2 = coords
                width = image.shape[1]
                coords = (width - x2, y1, width - x1, y2)
            boxes.append(Detection(label, float(score), tuple(coords)))
        return boxes

    def aperture_pass(self, image, tensor, prompts):
        # The request lock also serializes this vocabulary switch. Restore
        # the shared detector even on failure, including cached image state.
        try:
            self._use(prompts, tensor)
            return self._predict(image, 832, prompts)
        finally:
            self.world.predictor = None
            self._use(CLASSES, self.catalog)

    def __call__(self, image):
        # The service serializes calls. The predictor caches the vocabulary,
        # tensor inputs and original images, so discard it between views too.
        try:
            detections = self._predict(image, 832, CLASSES)
            self.world.predictor = None
            self._use(STRUCTURE, self.openings)
            detections.extend(
                self._predict(cv2.flip(image, 1), 640, STRUCTURE, mirrored=True)
            )
            return reconcile(detections)
        finally:
            self.world.predictor = None
            self._use(CLASSES, self.catalog)


class Depth:
    """Offline metric depth. The experimental tools default to the small checkpoint."""

    def __init__(self, path=None):
        from transformers import AutoImageProcessor, DepthAnythingForDepthEstimation

        path = path or WEIGHTS / "depth"
        self.processor = AutoImageProcessor.from_pretrained(
            path, local_files_only=True, use_fast=False
        )
        self.model = DepthAnythingForDepthEstimation.from_pretrained(
            path, local_files_only=True
        ).eval()

    def unmasked(self, image):
        import torch

        rgb = cv2.cvtColor(image, cv2.COLOR_BGR2RGB)
        with torch.inference_mode():
            output = self.model(**self.processor(images=rgb, return_tensors="pt"))
            depth = self.processor.post_process_depth_estimation(
                output, target_sizes=[image.shape[:2]]
            )[0]["predicted_depth"].numpy()
        return depth

    def __call__(self, image, detections):
        depth = self.unmasked(image)
        for det in detections:
            if det.label not in ("door", "window"):
                x1, y1, x2, y2 = map(round, det.box)
                depth[max(0, y1) : y2, max(0, x1) : x2] = np.nan
        return depth
