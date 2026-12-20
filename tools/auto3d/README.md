# Auto 3D for Wolvic on Quest

This prototype adds subtle binocular disparity to ordinary fullscreen videos. It uses a Windows PC with an NVIDIA GPU and an authorized USB debugging connection. It does not reconstruct the missing field of view of VR180 footage.

## Local setup

1. Use a Python environment with CUDA-enabled PyTorch, Transformers, safetensors, NumPy and OpenCV. The tested versions include PyTorch 2.14.1+cu130 and Transformers 5.21.0.
2. Place [config.json](https://huggingface.co/depth-anything/Depth-Anything-V2-Small-hf/resolve/5426e4f0f36572d16453bbda7a8389317b1bef99/config.json) and [model.safetensors](https://huggingface.co/depth-anything/Depth-Anything-V2-Small-hf/resolve/5426e4f0f36572d16453bbda7a8389317b1bef99/model.safetensors) in the ignored tools/auto3d/model directory. The loader checks the weight digest and uses only local files.
3. Build the OculusVR Gecko generic debug APK from this branch. Connect the Quest over USB. From the project root run the following in PowerShell.

```powershell
./tools/auto3d/run.ps1 -Python python -Adb adb
```

Supply absolute paths if necessary. Use -Serial to choose a headset. Wait for the ready message. While running, each service checks its USB mapping every three seconds and restores it when the same authorized headset reconnects. If a stream ended during sleep, enable Auto 3D again in fullscreen. Use Ctrl+C in the server console when finished.

4. In Wolvic, open the player fullscreen. Open Size and curve and press Enable or choose Subtle (50%), Standard (100%) or Strong (200%). The depth slider adjusts disparity in 5% steps up to 600%. The last strength is saved locally. Moving the slider while disabled only changes the saved setting. Select Disable to return to 2D. Leaving fullscreen also turns off the effect. Switching between flat and curved surfaces requires re-enabling it.

## Quality panel

Restart the PC server after upgrading from W3D1. The updated server still accepts older clients.
For the optional Base profile, put config.json and model.safetensors from
[Depth Anything V2 Base](https://huggingface.co/depth-anything/Depth-Anything-V2-Base-hf/tree/b1958afc87fb45a9e3746cb387596094de553ed8)
in tools/auto3d/model/base. Base is licensed CC BY-NC 4.0. No weights are bundled.

Browser width applies to all Quest Gecko windows after a full process restart. Auto preserves
the existing DPI setting. The other options target 1280, 1920, 2560 or 3840 pixels at the
configured window size. Try 1920 first. Higher values increase memory and rendering costs.
The stereo output remains 1920 pixels per eye.

Depth profiles are 392×224, 518×294 (default), 686×392 and 896×504. Start with Small,
Balanced, Edges and Stabilize. Switching size, filters or model reconnects an active stream.
Strength, pop-out and rendering mode change live. Positive pop-out places more of the scene
in front of the virtual screen. The shader limits each eye offset to 2% of its texture width.
Balanced and Cinema check multiple source positions for occlusion and sample nearby background
when no candidate projects to the output pixel. Missing detail can still cause artifacts.

## Data flow and limits

The user enables processing for the active fullscreen session. The source is the rendered browser page, including any visible controls or subtitles. Only enable it for content you intend to share with your PC. The client excludes private sessions and detected DRM, and checks session identity, focus and URL on capture. It sends raw RGBA samples at the selected depth resolution to the ADB abstract socket wolvic_auto3d. ADB forwards to 127.0.0.1 port 49178. The server accepts one connection, replies with one byte per depth sample and logs aggregate timings. No frame files are created. Use a trusted computer. The W3D2 handshake checks protocol compatibility and does not authenticate the computer.

The model uses a CUDA graph for the active size. A smoothed depth range limits changes across frames. The renderer applies opposite horizontal displacements to the same captured bitmap and submits an SBS layer with per-eye crops. Input stays on the original window. The stereo texture is 3840 × 1080 for 16:9 video. Source sharpness depends on the Gecko surface. The prototype targets 30 updates per second and does not adjust audio timing or reconstruct occluded areas. Fine edges, rapid motion and cuts can cause artifacts.

## Checks

Run test_refine.py for synthetic edge, motion and scene-cut checks. Run benchmark.py --base
to test both models over local TCP with synthetic input. The optional --upscale switch
requires Spandrel and WOLVIC_UPSCALER pointing to the verified realesr-animevideov3.pth.
This PC-only test is separate from the streaming server and browser.

Run verify.py without a headset streaming to check the local request and response path. Run depth.py with a 120-frame or longer test video in build/quest-review/marker.mp4 to benchmark the model. The first 20 iterations warm up the GPU. Use adb logcat -s AutoDepth:I for timing summaries. Times end when the app submits a stereo buffer and exclude display scanout.

## Offline downloads on Windows

Use the debug APK on a trusted Quest and PC. Install yt-dlp and PyAV in the same Python environment.
For enhancement also install Spandrel and set WOLVIC_UPSCALE_DIR to the local directory containing
realesr-animevideov3.pth and RealESRGAN_x2plus.pth. Only pinned weights are loaded. Run
`./tools/auto3d/offline.ps1 -Python python -Adb adb` after connecting the headset.
The script pairs the PC with the private files of com.igalia.wolvic.dev and forwards a second
USB socket to the queue on loopback port 49179. The queue restores its own USB mapping after reconnecting.
The queue runs independently of the live server and stops at sign-out. Pending source URLs are held in memory. Finished videos and pending Quest transfers survive a queue restart.

Open a regular, non-private fullscreen player, then Size and curve / Download. Select a preset
or change output height, enhancement and SBS model independently. Queue on PC sends a link only
after confirmation. The renderer uses the saved Auto 3D strength, foreground boost and pop-out at that instant.
Original saves the available stream without enhancement. Output height is limited to 2160
and width to 3840 per eye. SBS is full width, left eye first. Rendered MKV files keep the first
audio track. Each job gets a directory under Quest-Local/Videos with an original and preset.json.
Active jobs can be cancelled from My videos. Finished originals are retained. The worker
checks for 4 GiB free space periodically. Processing can compete with live playback for GPU resources.

The built-in extension checks fullscreen documents including iframes. It tries the current HTTPS
media source, a single observed HLS/DASH manifest for blob playback, or the embed URL. Signed URLs
may include temporary access tokens. Cookies and browser storage are never exported. Only use
links intended for your PC and content you can save. Login-only sites, DRM, live streams,
nonstandard players, network restrictions and expired links can prevent downloads.

Run `node tools/auto3d/test_source.js` for mocked document metadata and
`python tools/auto3d/test_offline.py` for generated MP4, HLS and DASH fixtures with FFmpeg on PATH.
Setting WOLVIC_UPSCALE_DIR enables both GPU model combinations in the latter test.

## My videos

On Quest Dev, open Size and curve / My videos. The Download panel remembers the selected destination.

- PC + Quest is the initial default. It keeps both versions on PC and automatically copies the
  finished result (or the original for an unprocessed job) to Movies/Wolvic via Android MediaStore.
- PC only leaves the video on the PC. Open My videos to stream or copy it on demand.
- Stream from PC also offers immediate playback in the download panel once the job finishes.
  No permanent copy is required on the headset.

The paired PC service only listens on loopback. Use USB or an already paired wireless ADB
transport. Pass the selected ADB serial to offline.ps1 when starting the service. When disconnected
the PC retries pending transfers. An interrupted file is discarded and the transfer starts over.
If less than 1 GiB would remain on Quest, free space and request the transfer again.
The Quest player selected by the user receives a read grant for that file. Seeking uses ranged
reads through the USB or wireless ADB bridge. Player and codec support vary. Pick SBS in the
player for full-width stereo if necessary. Offline copies can play without a running PC.

Deleting on Quest removes the app-owned copy. Deleting on PC removes the original and the
processed output of that job. Both require confirmation, and each keeps the other device intact.
Job folders are indexed by generated identifiers and timestamps, without thumbnails or source URLs.
Pairing files, the library and generated media live under the ignored Quest-Local directory.

Run test_library.py for queue, restart, transfer, deletion and stream tests. CinemaLibraryTest
accepts instrumentation arguments fixture (job UUID) and sha256 for an already copied synthetic
file over 1 MiB. The optional removeFixture=true deletes only the matching verified Quest copy.
