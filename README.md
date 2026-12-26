# KT Video Logo Editor

A Windows desktop video editor for applying brand treatments to local videos in batches. The installer includes FFmpeg and FFprobe, so users do not need a separate FFmpeg download. Original files are never overwritten.

## Features

- Dark, resizable Windows desktop interface
- Multi-video queue with sequential processing to avoid exhausting memory and codecs
- Logo overlay with five positions, adjustable size, and Lanczos downscaling
- Intro/outro still image at the start, end, or both, with adjustable duration
- Scrolling text with direction, placement, color, style, speed, repeat count, and interval controls
- Text watermark with adjustable size, opacity, fixed placement, or five movement styles
- Original, 1080p, and 720p resolution options; source media is never upscaled
- Original, 30 FPS, or 60 FPS output
- Automatic NVENC / Intel Quick Sync / AMD AMF H.264 selection when available, with CPU fallback
- Fast, balanced, and high-quality CPU encoding presets
- Per-video progress, batch progress, error details, and cancellation
- Run an active batch in the background from the tray. Open the tray menu to return to the editor. If a system tray is unavailable, the window minimizes to the taskbar.
- Selectable export logs with a one-click copy action
- Video thumbnails in the batch queue and image previews for selected logo and intro/outro photos
- Multi-select videos in one file-picker pass using Ctrl or Shift
- Choose any export folder; the selection is remembered on this PC
- Installer shortcut prompt lets users choose whether to create desktop and Start menu shortcuts

## Requirements

- Windows 10/11, 64-bit
- JDK 17 for development and building

The installer includes FFmpeg 9.1 and FFprobe in the application resources. On first launch, the app unpacks them to `%LOCALAPPDATA%\KT Video Logo Editor\FFmpeg\bin`, verifies their checksums, and repairs incomplete copies automatically; no separate FFmpeg setup is required. Hardware encoders are optional: the app uses one if FFmpeg exposes it and the installed driver can start it, otherwise export retries with `libx264`.

The bundled FFmpeg essentials build is from Gyan.dev and is licensed under GPLv3. Its license, build information, and FFmpeg 9.1 source archive are unpacked alongside the binaries in the local app data `FFmpeg` folder.
Before redistributing the installer, verify the corresponding-source obligations for the full Gyan.dev build and its linked third-party libraries; the FFmpeg source archive alone may not satisfy them.

## Run from source

```powershell
.\gradlew.bat :desktopApp:run
```

In the app, add videos, choose overlays and an output folder, then start the batch export.

## Build a Windows installer

Run on Windows with JDK 17, WiX Toolset 3 on `PATH`, and an internet connection for the first packaging build. Gradle downloads, verifies, and bundles FFmpeg 9.1. For an existing copy of the matching archive, pass `-PffmpegArchive=C:/path/to/ffmpeg-9.1-essentials_build.zip`.

```powershell
.\gradlew.bat :desktopApp:test
.\gradlew.bat :desktopApp:packageExe
```

After the build, the installer is also copied to the repository's top-level `KT Video Logo Editor Installer (Updated).exe` file for easy access. The original build output remains under `desktopApp/build/compose/binaries/main/exe/`. During setup, users can choose whether to create desktop and Start menu shortcuts. The app creates its persistent `FFmpeg\bin` folder on first launch.

## Encoding notes

- Each video is exported independently and sequentially to avoid competing for memory and codec resources. A failure in one item does not discard the rest of the batch.
- Outputs use H.264 video and AAC audio in MP4 containers.
- Logo images are not enlarged beyond their source pixel dimensions, and downscaling uses Lanczos filtering. Source image quality still limits the sharpness of the final logo.
- Auto mode tests NVIDIA, Intel, and AMD H.264 encoders in order and uses the first working encoder. It retries with the CPU encoder if hardware encoding fails during export.
- Fast mode prioritizes CPU encoding speed; Balanced and High quality use slower presets for additional detail.
- Cancelling stops the active FFmpeg process. Output is written to a temporary file and published only after a successful export. Incomplete files are removed.
