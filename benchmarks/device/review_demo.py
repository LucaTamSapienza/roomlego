"""Loopback fixture to exercise Android furniture review after a real CameraX sweep."""

if __name__ == "__main__":
    import argparse
    import os
    from tempfile import TemporaryDirectory

    import app
    import uvicorn
    from geometry import Detection, VisualHint

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--walls",
        action="store_true",
        help="Simulate overlapping proposals beyond one wall",
    )
    args = parser.parse_args()

    class Demo:
        def analyze(self, image, frame, meta):
            h, w = image.shape[:2]
            if args.walls and frame.index == 0:
                return [
                    Detection(
                        kind,
                        0.8,
                        (w * 0.4, h * 0.2, w * 0.6, h * 0.45),
                        hint=VisualHint(beyond=True),
                    )
                    for kind in ("chair", "desk", "tv")
                ]
            if frame.index in (0, 5, 15):
                return [Detection("chair", 0.7, (0.0, h * 0.51, w * 0.2, h * 0.88))]
            return []

    with TemporaryDirectory() as tmp:
        os.environ.update(
            ROOMLEGO_DEMO="1",
            DEPLOY_MODE="edge",
            ROOMLEGO_QUALITY="0",
            VISION_BACKEND="opencv",
            CLOUD_API_URL="http://127.0.0.1:19880",
            OUTBOX_PATH=f"{tmp}/outbox.db",
        )
        os.environ.pop("ROOMLEGO_OMEGA", None)
        app.opencv = Demo()
        uvicorn.run(app.app, host="127.0.0.1", port=19800)
