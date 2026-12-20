# Auto 3D for Wolvic on Quest

This prototype adds subtle binocular disparity to ordinary fullscreen videos. It uses a Windows PC with an NVIDIA GPU and an authorized USB debugging connection. It does not reconstruct the missing field of view of VR180 footage.

## Local setup

1. Use a Python environment with CUDA-enabled PyTorch, Transformers, safetensors, NumPy and OpenCV. The tested versions include PyTorch 2.14.1+cu130 and Transformers 5.21.0.
2. Place [config.json](https://huggingface.co/depth-anything/Depth-Anything-V2-Small-hf/resolve/5426e4f0f36572d16453bbda7a8389317b1bef99/config.json) and [model.safetensors](https://huggingface.co/depth-anything/Depth-Anything-V2-Small-hf/resolve/5426e4f0f36572d16453bbda7a8389317b1bef99/model.safetensors) in the ignored tools/auto3d/model directory. The loader checks the weight digest and uses only local files.
3. Build the OculusVR Gecko generic debug APK from this branch. Connect the Quest over USB. From the project root run the following in PowerShell.

```powershell
./tools/auto3d/run.ps1 -Python python -Adb adb
```

Supply absolute paths if necessary. Use -Serial to choose a headset. Wait for the ready message. Re-run the command after reconnecting USB. Use Ctrl+C in the server console when finished.

4. In Wolvic, open the player fullscreen. Open Size and curve and press Enable or choose Subtle (50%), Standard (100%) or Strong (200%). The depth slider adjusts disparity in 5% steps up to 300%. The last strength is saved locally. Moving the slider while disabled only changes the saved setting. Select Disable to return to 2D. Leaving fullscreen also turns off the effect. Switching between flat and curved surfaces requires re-enabling it.

## Data flow and limits

The user enables processing for the active fullscreen session. The source is the rendered browser page, including any visible controls or subtitles. Only enable it for content you intend to share with your PC. The client excludes private sessions and detected DRM, and checks session identity, focus and URL on capture. It sends raw 392 × 224 RGBA samples to the ADB abstract socket wolvic_auto3d. ADB forwards to 127.0.0.1 port 49178. The server accepts one connection, replies with one byte per depth sample and logs aggregate timings. No frame files are created. Use a trusted computer. The W3D1 handshake checks protocol compatibility and does not authenticate the computer.

The model runs at a fixed shape via CUDA Graphs. A smoothed depth range limits changes across frames. The renderer applies opposite horizontal displacements to the same captured bitmap and submits an SBS layer with per-eye crops. Input stays on the original window. The stereo texture is 3840 × 1080 for 16:9 video. Source sharpness depends on the Gecko surface. The prototype targets 30 updates per second and does not adjust audio timing or reconstruct occluded areas. Fine edges, rapid motion and cuts can cause artifacts.

## Checks

Run verify.py without a headset streaming to check the local request and response path. Run depth.py with a 120-frame or longer test video in build/quest-review/marker.mp4 to benchmark the model. The first 20 iterations warm up the GPU. Use adb logcat -s AutoDepth:I for timing summaries. Times end when the app submits a stereo buffer and exclude display scanout.
