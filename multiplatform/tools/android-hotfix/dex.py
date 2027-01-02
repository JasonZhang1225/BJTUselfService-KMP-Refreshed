"""Minimal DEX header, ID tables and class_data reader for build-time compatibility checks."""
import struct

PACKAGE = "Lteam/bjtuss/bjtuselfservice/kmp/"
RULES = PACKAGE + "hotfix/HotfixRules;"


ACADEMIC = "Lteam/bjtuss/bjtuselfservice/shared/hotfix/AcademicRulesKt;"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def parse(data):
    require(data.startswith(b"dex\n"), "Expected DEX")

    def word(i):
        return struct.unpack_from("<I", data, i)[0]

    def short(i):
        return struct.unpack_from("<H", data, i)[0]

    def table(offset, stride):
        start = word(offset + 4)
        return range(start, start + word(offset) * stride, stride)

    def leb(i):
        value = 0
        for shift in range(0, 35, 7):
            byte = data[i]
            i += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, i
        raise ValueError("Invalid LEB128")

    def string(i):
        _, start = leb(word(i))
        return data[start:data.index(0, start)].decode("utf8", "replace")

    strings = [string(i) for i in table(56, 4)]
    types = [strings[word(i)] for i in table(64, 4)]

    def parameters(p):
        return tuple(types[short(p + 4 + 2*j)] for j in range(word(p))) if p else ()

    protos = [(types[word(p+4)], parameters(word(p+8))) for p in table(72, 12)]
    fields = [(types[short(p)], strings[word(p+4)], types[short(p+2)], None) for p in table(80, 8)]
    methods = [(types[short(p)], strings[word(p+4)], *protos[short(p+2)]) for p in table(88, 8)]
    classes = {}
    for p in table(96, 32):
        name = types[word(p)]
        parent = types[word(p+8)] if word(p+8) != 0xffffffff else None
        members = {}
        classes[name] = (parent, parameters(word(p+12)), word(p+4), members)
        cursor = word(p+24)
        if not cursor:
            continue
        sizes = []
        for _ in range(4):
            size, cursor = leb(cursor)
            sizes.append(size)
        for kind, count in enumerate(sizes):
            index = 0
            for _ in range(count):
                delta, cursor = leb(cursor)
                index += delta
                flags, cursor = leb(cursor)
                if kind >= 2:
                    _, cursor = leb(cursor)
                member = (methods if kind >= 2 else fields)[index]
                require(name == member[0], "Member owner mismatch")
                members[member[1:]] = flags
    return classes, set(types)


def validate(base, payload):
    classes, types = parse(payload)
    import re
    required = {RULES, ACADEMIC}
    added = classes.keys() - required
    require(required <= classes.keys() and len(added) <= 16 and all(
        re.fullmatch(r"Lteam/bjtuss/bjtuselfservice/shared/hotfix/PatchFeature[A-Za-z0-9_]+;", name)
        and name not in base and classes[name][:2] == ("Ljava/lang/Object;", ())
        for name in added
    ), "Only HotfixRules, AcademicRulesKt and new PatchFeature helpers are allowed")
    for name in required:
        require(base.get(name) == classes[name], f"{name} ABI mismatch")
    allowed = {RULES, ACADEMIC, "Ljava/lang/Object;", "Ljava/lang/String;", "Ljava/lang/Math;",
               "Ljava/lang/StringBuilder;", "Ljava/lang/Double;", "Lkotlin/Metadata;",
               "Lorg/jetbrains/annotations/NotNull;"}
    require(all(not t.lstrip("[").startswith("L") or t in allowed or t in added for t in types), "Unexpected dependency")


def verify_loader_diff(base, rebuilt):
    after, _ = parse(rebuilt)
    loaders = {t for t in base if t.startswith("Lcom/tencent/tinker/loader/") or
               t in (PACKAGE + "BjtuApplication;", PACKAGE + "StartupGuard;")}
    require(len(loaders) > 2 and base.keys() - loaders == after.keys(), "Unexpected loader removal")
    require(all(after[t] == base[t] for t in after), "Base class signature changed")
