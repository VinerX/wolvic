"""Local-only VOD conversion. Preserve presentation timestamps and the first audio track."""
from fractions import Fraction
import heapq
import os
from pathlib import Path

import av
import cv2
import numpy as np


def open_local(path):
    return av.open(str(path), options={'protocol_whitelist': 'file',
                                      'format_whitelist': 'mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,mpegts,aac,ogg'})


def combine(paths, output, progress):
    from contextlib import ExitStack
    with ExitStack() as stack:
        inputs = [stack.enter_context(open_local(p)) for p in paths]
        video = next(i for i in inputs if i.streams.video)
        audio = next(i for i in inputs if i != video and i.streams.audio)
        out = stack.enter_context(av.open(str(output), 'w'))

        def packets(container, source, target):
            for packet in container.demux(source):
                if packet.dts is not None:
                    packet.stream = target
                    yield packet

        tracks = [(video, video.streams.video[0]), (audio, audio.streams.audio[0])]
        streams = [packets(i, s, out.add_stream_from_template(s)) for i, s in tracks]
        for packet in heapq.merge(*streams, key=lambda p: p.dts * p.time_base):
            progress('download')
            out.mux(packet)
    return output


def disparity(depth, strength, pop, foreground):
    # Same per-eye projection as cinema_stereo.glsl.
    near = np.maximum(0, 2 * depth - 1)
    boosted = depth + .5 * (foreground / 100) * near * near
    raw = (boosted - (.5 - .004 * pop)) * (.012 * strength / 100)
    excess = np.maximum(0, raw - .015)
    return np.clip(raw, -.02, .015) + excess / (1 + excess / .065)


def project(rgb, z, strength, pop, foreground=0):
    # Forward projection with a nearest-surface depth buffer. Fill gaps from the farther side.
    h, w = z.shape
    x = np.arange(w, dtype=np.int32)[None, :]
    rows = np.arange(h, dtype=np.int32)[:, None]
    def shift(depth):
        return disparity(depth, strength, pop, foreground) * w

    delta = shift(z)
    eyes = []
    for sign in (1, -1):
        dest = np.rint(x + sign * delta).astype(np.int32).clip(0, w - 1)
        front = np.full((h, w), -1, np.float32)
        np.maximum.at(front, (rows, dest), z)
        hole = front < 0
        left = np.maximum.accumulate(np.where(hole, -1, x), axis=1)
        right = np.minimum.accumulate(np.where(hole, w, x)[:, ::-1], axis=1)[:, ::-1]
        l, r = left.clip(0, w - 1), right.clip(0, w - 1)
        fill = np.where((right == w) | ((left >= 0) & (front[rows, l] < front[rows, r])), l, r)
        sample = np.where(hole, fill, x)
        source = sample - sign * shift(front[rows, sample])
        eyes.append(cv2.remap(rgb, source.astype(np.float32), np.broadcast_to(rows, z.shape).astype(np.float32),
                              cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE))
    return np.concatenate(eyes, axis=1)


class Converter:
    def __init__(self, config, size):
        self.config, self.size = config, size
        self.depth = self.up = None
        if config['depth']:
            from depth import Depth
            from refine import Refiner
            self.depth = Depth(base=config['depth'] == 2)
            self.refine = Refiner(True, True)
        if config['up']:
            from upscale import Upscaler
            name = ('realesr-animevideov3.pth', 'RealESRGAN_x2plus.pth')[config['up'] - 1]
            self.up = Upscaler(Path(os.environ['WOLVIC_UPSCALE_DIR']) / name)

    def convert(self, rgb):
        if self.depth:
            small = cv2.resize(rgb, (896, 504), interpolation=cv2.INTER_AREA)
            depth = self.refine.encode(self.depth.predict(small), small)
        if self.up:
            rgb = self.up.enhance(rgb, self.size)
        else:
            rgb = cv2.resize(rgb, self.size, interpolation=cv2.INTER_LANCZOS4)
        if self.depth:
            z = cv2.resize(depth, self.size, interpolation=cv2.INTER_LINEAR).astype(np.float32) / 255
            return project(rgb, z, self.config['strength'], self.config['pop'], self.config.get('foreground', 0))
        return rgb


def render(source, output, config, progress):
    with open_local(source) as video, av.open(str(output), 'w') as out:
        track = video.streams.video[0]
        if not 0 < track.width <= 8192 or not 0 < track.height <= 4320:
            raise ValueError('unsupported dimensions')
        h = config['height'] or track.height
        scale = min(1., 3840 * track.height / (h * track.width), 2160 / h)
        size = (max(2, round(h * scale * track.width / track.height / 2) * 2),
                max(2, round(h * scale / 2) * 2))
        converter = Converter(config, size)
        encoder = out.add_stream('libx264', rate=track.average_rate or Fraction(30))
        encoder.width = size[0] * (2 if config['depth'] else 1)
        encoder.height = size[1]
        encoder.pix_fmt = 'yuv420p'
        encoder.time_base = track.time_base
        encoder.codec_context.time_base = track.time_base
        encoder.options = {'crf': '17', 'preset': 'veryfast', 'threads': '4'}
        if config['depth']:
            encoder.metadata['stereo_mode'] = 'left_right'
        streams = [track]
        if video.streams.audio:
            audio = video.streams.audio[0]
            copied = out.add_stream_from_template(audio)
            streams.append(audio)
        count = 0
        for packet in video.demux(*streams):
            if packet.stream.type == 'audio':
                if packet.dts is not None:
                    packet.stream = copied
                    out.mux(packet)
                continue
            for frame in packet.decode():
                percent = -1
                if video.duration and frame.time is not None:
                    percent = min(99, max(0, int((frame.time * av.time_base - (video.start_time or 0))
                                                / video.duration * 100)))
                progress('render', percent)
                pixels = converter.convert(frame.to_ndarray(format='rgb24'))
                result = av.VideoFrame.from_ndarray(pixels, format='rgb24')
                result.pts, result.time_base = frame.pts, frame.time_base
                for encoded in encoder.encode(result):
                    out.mux(encoded)
                count += 1
        if not count:
            raise ValueError('empty video')
        for encoded in encoder.encode():
            out.mux(encoded)
