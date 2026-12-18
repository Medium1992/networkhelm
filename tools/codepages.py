from pathlib import Path
import struct


def character(value, codec):
    try:
        text = value.decode(codec)
    except UnicodeDecodeError:
        return 0
    return ord(text) if len(text) == 1 else 0


def table(cp):
    codec = f"cp{cp}"
    single = [character(bytes([n]), codec) for n in range(128, 256)]
    if cp == 936:
        single[0] = 0x20ac
    yield from single
    if cp < 1000:
        for lead in range(128, 256):
            for trail in range(64, 256):
                yield character(bytes([lead, trail]), codec)


out = Path(__file__).resolve().parents[1] / "app/shared/src/commonMain/composeResources/files/codepages.bin"
with out.open("wb") as file:
    for page in [*range(1250, 1259), 932, 936, 949, 950]:
        chars = list(table(page))
        file.write(struct.pack(f"<HH{len(chars)}H", page, len(chars), *chars))
