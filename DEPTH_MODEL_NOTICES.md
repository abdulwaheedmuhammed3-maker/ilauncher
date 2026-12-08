# Depth engine model notices

iLauncher uses the **Depth Anything V2 Small** quantized ONNX model for local, single-image relative-depth estimation.

- Model family: Depth Anything V2 Small (ViT-Small)
- Model asset: `depthanythingv2-vits-dynamic-quant.onnx`
- Model download endpoint: [combatwombat/tiefling model assets](https://github.com/combatwombat/tiefling/tree/main/site/public/models)
- Original model source and license: [Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2)
- Model license: Apache-2.0 for the Small weights. Base, Large and Giant checkpoints have different, non-commercial terms; iLauncher does not use those checkpoints.
- Runtime: [ONNX Runtime](https://github.com/microsoft/onnxruntime), distributed under the MIT License.

The model is downloaded on demand after the user chooses to generate a depth map. It is stored in the app's private files directory and used locally. Wallpaper photos and generated depth maps remain in app-private storage; iLauncher does not upload them to a server.

The quantized ONNX export is provided by the tiefling project. iLauncher does not include that model binary in its source repository or build artifact; the download happens only when the depth feature is explicitly requested.

This notice is an attribution summary, not a replacement for the full license texts linked above.
