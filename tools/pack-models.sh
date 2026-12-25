#!/bin/bash
# Downloads the models listed in models.txt, checks each file, and packs each model into the one file people download.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$1"; cd "$1"
while read -r id part sha link; do
  curl -sSfL --retry 3 -o "$id-$part" "$link"
  echo "$sha  $id-$part" | sha256sum -c -
done < "$here/core/src/main/resources/models.txt"
# Apache 2.0 asks for its text, who made it and what was changed.
cp "$here/licences/apache-2.0.txt" LICENCE.txt
pack() {
  printf '%s\n' "$3" > ABOUT.txt
  rm -f "Mnemosyne-$2.model"
  # Not squeezed: it wouldn't get smaller, and opening it would take longer.
  zip -0 -X -q "Mnemosyne-$2.model" ABOUT.txt LICENCE.txt "$1"-*
}
pack small Small "PE-Core-S16-384, from Meta's Perception Encoder. Apache License 2.0.
https://huggingface.co/facebook/PE-Core-S16-384
Changed from the original: converted and shrunk to 8-bit for ARM processors by the Aves project.
https://huggingface.co/sliderforthewin/aves-smart-search"
pack standard Standard "SigLIP 2 base, patch 16, 224, by Google. Apache License 2.0.
https://huggingface.co/google/siglip2-base-patch16-224
Changed from the original: converted and shrunk to 8-bit by the ONNX Community.
https://huggingface.co/onnx-community/siglip2-base-patch16-224-ONNX"
