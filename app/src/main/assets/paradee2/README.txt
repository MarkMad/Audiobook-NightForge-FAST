Paradee v2f_lite — fast English voice ("heart_fast")
====================================================

This directory bundles the single-voice "fast" English Paradee model used by
the selectable NightForge FAST voice "heart_fast" (label: Paradee v2f_lite
(fast)). The existing eight-voice Paradee-8M-v1.3 model stays in
assets/paradee/ and is unchanged.

Files
-----
paradee_v2f_lite.onnx   2,642,629 bytes
  SHA-256 35a9dd81e2ac0d52e14786a35935f6e4183dc9dd3b63b168831be2eefba5121d
  The v2f lite ONNX graph, redistributed unmodified as published.

config.json
  Engine config for this model: 24 kHz, 178-token vocabulary (byte-identical
  to assets/paradee/config.json), one voice ("heart_fast"). Also records the
  upstream provenance and license.

Upstream
--------
Source:  https://mesmer.tools/paradee/onnx/paradee_v2f_lite.onnx
         (MesmerTools, https://mesmer.tools/paradee/ and
         https://mesmer.tools/free-tools/tts-generator)
License: Apache License, Version 2.0
         (full text in licenses/APACHE-2.0.txt at the repo root)

Paradee v2f_lite is MesmerTools' rebuild of Paradee-8M, which is itself a
distillation of Kokoro-82M. Credits:
  - Paradee-8M by Sahil Mahendrakar
    https://huggingface.co/sahilmahendrakar/Paradee-8M-v1.3 — Apache-2.0
  - Kokoro-82M by hexgrad
    https://huggingface.co/hexgrad/Kokoro-82M — Apache-2.0
  - Paradee v2f_lite by MesmerTools
    https://mesmer.tools/paradee/ — Apache-2.0

Model interface
---------------
inputs:  input_ids int64 [1, T] (T <= 512, single voice; no `voice` input)
         speed float32 [1]
output:  waveform float32 [1, samples] at 24,000 Hz
The graph is the "Heart" voice (Kokoro af_heart); it replaces no existing
voice and is only used when "heart_fast" is selected.

See THIRD_PARTY_NOTICES.md and NOTICE at the repo root for the project-wide
attribution list.
