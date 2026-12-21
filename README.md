# KT Video Logo Editor

A Windows desktop video editor for adding a sharp logo, scrolling text, and a text watermark to many videos in one batch. The app uses Kotlin, Compose Desktop, and a local FFmpeg installation.

## Features

- Dark, resizable Windows desktop interface
- Multi-video queue with sequential processing to avoid exhausting memory and codecs
- Logo overlay with corner placement, adjustable size, and high-quality Lanczos downscaling
- Scrolling text with adjustable size and a small gap from the bottom edge
- Text watermark with adjustable size and opacity
- Original, 1080p, and 720p output size limits
- Per-video progress, batch progress, error details, and cancellation
- Saves new MP4 files to `Videos/KT-Video-Logo-Editor`; original files are not changed

## Requirements

- Windows 10/11, 64-bit
- FFmpeg with the `libx264` encoder
- JDK 17 for development and building

FFmpeg is intentionally not bundled. Install an FFmpeg build that includes `libx264`, add it to `PATH`, or select `ffmpeg.exe` inside the app. The app looks for `ffprobe.exe` beside FFmpeg or on `PATH` to show accurate progress.

## Run from source

```powershell
.\gradlew.bat :desktopApp:run
```

In the app, add videos, choose overlays and an output folder, then start the batch export.

## Build a Windows installer

Run on Windows with JDK 17, Gradle 8.14.3 or later, and WiX Toolset 3 installed:

```powershell
.\gradlew.bat :desktopApp:test
.\gradlew.bat :desktopApp:packageExe
```

The installer is written under `desktopApp/build/compose/binaries/main/exe/`. FFmpeg remains a separately installed application.

## Encoding notes

- Each video is exported independently and sequentially. A failure in one item does not discard the rest of the batch.
- Outputs use H.264 video and AAC audio in MP4 containers.
- Logo images are never enlarged beyond their source pixel dimensions, and downscaling uses Lanczos filtering. Source image quality still limits the sharpness of the final logo.
- Cancelling stops the active FFmpeg process. Any incomplete output is removed.
