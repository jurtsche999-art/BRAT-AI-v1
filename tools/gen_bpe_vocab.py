#!/usr/bin/env python3
"""bpe.model (sentencepiece protobuf) -> bpe.vocab (text 'piece score' per line),
формат, который ждёт simple-sentencepiece в sherpa-onnx (online transducer, hotwords)."""
import struct
import sys


def varint(buf, pos):
    result = 0
    shift = 0
    while True:
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not b & 0x80:
            return result, pos
        shift += 7


def fields(buf, pos=0, end=None):
    end = len(buf) if end is None else end
    while pos < end:
        tag, pos = varint(buf, pos)
        field, wt = tag >> 3, tag & 7
        if wt == 0:
            v, pos = varint(buf, pos)
            yield field, v
        elif wt == 1:
            v = buf[pos:pos + 8]
            pos += 8
            yield field, v
        elif wt == 2:
            ln, pos = varint(buf, pos)
            yield field, buf[pos:pos + ln]
            pos += ln
        elif wt == 5:
            v = buf[pos:pos + 4]
            pos += 4
            yield field, v
        else:
            raise ValueError('wiretype %d' % wt)


def main(src, dst):
    data = open(src, 'rb').read()
    out = []
    for field, val in fields(data):
        if field != 1:
            continue
        piece, score = None, 0.0
        for f, v in fields(val):
            if f == 1:
                piece = v.decode('utf-8')
            elif f == 2:
                score = struct.unpack('<f', v)[0]
        out.append((piece, score))
    with open(dst, 'w', encoding='utf-8') as f:
        for piece, score in out:
            f.write('%s %r\n' % (piece, score))
    print(len(out), 'pieces ->', dst)


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
