# Optional on-device intent model

1. Add Gradle deps: `org.tensorflow:tensorflow-lite` and `tensorflow-lite-support`.
2. Place `intent_classifier.tflite` under `app/src/main/assets/`.
3. Call the model from `SmsClassificationRouter` (or a small wrapper) with tokenizer + tensor I/O wired to your labels.

Until then, routing uses heuristics only (`SmsClassificationRouter.classifyHeuristic`).
