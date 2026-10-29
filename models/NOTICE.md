# Model attribution and separate terms

The four bundled ONNX models use the MSD MusiCNN feature extractor and mood heads
from the Music Technology Group (MTG), Universitat Pompeu Fabra, credited to Pablo Alonso.
They are ONNX conversions of the following Essentia checkpoints; weights are not original app code:

- https://essentia.upf.edu/models/feature-extractors/musicnn/msd-musicnn-1.pb
- https://essentia.upf.edu/models/classification-heads/mood_happy/mood_happy-msd-musicnn-1.pb
- https://essentia.upf.edu/models/classification-heads/mood_party/mood_party-msd-musicnn-1.pb
- https://essentia.upf.edu/models/classification-heads/mood_relaxed/mood_relaxed-msd-musicnn-1.pb

MTG model terms: **CC BY-NC-SA 4.0**, not the app's MIT license. A copy of the terms
is included. Official model information and licensing: https://essentia.upf.edu/models.html.
Commercial licensing is available from MTG. Preserve attribution and these terms when
redistributing model files or modified versions. The application source is separately MIT.

The ONNX conversion history is not included in this source snapshot. The SHA-256
manifest identifies the exact converted files used by this release; it does not claim
bit-for-bit reproducibility from the TensorFlow checkpoints.
