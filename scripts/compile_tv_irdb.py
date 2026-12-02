#!/usr/bin/env python3
"""
Biên dịch kho mã Hồng ngoại (IR) chuyên biệt cho TV từ các nguồn dữ liệu mở:
1. probonopd/irdb (CSV)
2. Flipper-IRDB / UberGuidoZ Flipper-IRDB (TVs/**/*.ir)
3. probonopd/lirc-remotes (decoded XML remotes cho TV)
4. Bộ mã TV nền tảng & các thương hiệu TV phổ biến tại Việt Nam / Đông Nam Á

Xuất ra kiến trúc Cách 1:
- app/src/main/assets/ir/tv_brands_index.json
- app/src/main/assets/ir/brands/<brandId>.json
"""

from __future__ import annotations

import argparse
import collections
import csv
import glob
import json
import os
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Dict, List, Optional, Tuple

REPO_ROOT = Path(__file__).resolve().parents[1]
ASSETS_IR_DIR = REPO_ROOT / "app" / "src" / "main" / "assets" / "ir"
BRANDS_OUT_DIR = ASSETS_IR_DIR / "brands"
INDEX_OUT_FILE = ASSETS_IR_DIR / "tv_brands_index.json"
BASELINE_JSON_FILE = REPO_ROOT / "scripts" / "baseline_tv_codesets.json"

DEFAULT_SCRATCH_SRC = Path(
    os.environ.get(
        "ZAZA_IRDB_SRC",
        "/home/thai/.gemini/antigravity-cli/brain/137060f6-f726-4b46-9fc9-d2d11144ccaf/scratch/irdb_src",
    )
)

VALID_PROTOCOLS = {
    "NEC",
    "NEC_EXT",
    "NECX",
    "NEC42",
    "NEC42_EXT",
    "SAMSUNG32",
    "SONY_SIRC",
    "RC5",
    "RC6",
    "KASEIKYO",
    "JVC",
    "SHARP",
    "RCA",
    "RCA_38",
    "XIAOMI",
    "PRONTO_HEX",
    "RAW",
}

VALID_TV_KEYS = [
    "POWER",
    "SOURCE",
    "MUTE",
    "VOL_UP",
    "VOL_DOWN",
    "CH_UP",
    "CH_DOWN",
    "DPAD_UP",
    "DPAD_DOWN",
    "DPAD_LEFT",
    "DPAD_RIGHT",
    "DPAD_CENTER",
    "BACK",
    "HOME",
    "MENU",
    "EXIT",
    "NUM_0",
    "NUM_1",
    "NUM_2",
    "NUM_3",
    "NUM_4",
    "NUM_5",
    "NUM_6",
    "NUM_7",
    "NUM_8",
    "NUM_9",
]
VALID_TV_KEY_SET = set(VALID_TV_KEYS)

POPULAR_VN_BRANDS: Dict[str, Tuple[int, str, List[str]]] = {
    "samsung": (1, "Samsung", ["sam sung", "tizen", "qled", "samsung tv"]),
    "lg": (2, "LG", ["lg tv", "webos", "goldstar", "oled lg"]),
    "sony": (3, "Sony", ["bravia", "sony tv", "trinitron"]),
    "tcl": (4, "TCL", ["tcl tv", "iffalcon", "falcon"]),
    "casper": (5, "Casper", ["casper tv", "casper thailand"]),
    "panasonic": (6, "Panasonic", ["viera", "national", "panasonic tv"]),
    "xiaomi": (7, "Xiaomi", ["mi tv", "redmi tv", "mitv", "mi"]),
    "coocaa": (8, "Coocaa", ["coocaa tv", "skyworth coocaa"]),
    "philips": (9, "Philips", ["philips tv", "ambilight"]),
    "sharp": (10, "Sharp", ["aquos", "sharp tv"]),
    "toshiba": (11, "Toshiba", ["regza", "toshiba tv"]),
    "skyworth": (12, "Skyworth", ["skyworth tv", "chuchuang"]),
    "hisense": (13, "Hisense", ["hisense tv", "vidaa"]),
    "asanzo": (14, "Asanzo", ["asanzo tv", "asanzo vietnam"]),
    "aqua": (15, "Aqua", ["aqua tv", "sanyo aqua", "haier aqua"]),
    "vsmart": (16, "Vsmart", ["vsmart tv", "vin", "vinsmart"]),
    "darling": (17, "Darling", ["darling tv"]),
    "jvc": (18, "JVC", ["jvc tv", "victor"]),
    "hitachi": (19, "Hitachi", ["hitachi tv"]),
    "sanyo": (20, "Sanyo", ["sanyo tv"]),
    "haier": (21, "Haier", ["haier tv", "haier android tv", "haier google tv"]),
    "vizio": (22, "Vizio", ["vizio tv", "smartcast", "vizio smartcast"]),
    "roku": (23, "Roku", ["roku tv", "tcl roku", "hisense roku", "sharp roku", "roku stick"]),
    "android": (24, "Android", ["android tv", "android box", "tv box", "mecool", "mi box"]),
    "google_tv": (25, "Google TV", ["googletv", "chromecast", "onn 4k", "google tv"]),
    "fire_tv": (26, "Fire TV", ["firetv", "amazon fire", "amazon tv", "fire tv omni", "fire stick"]),
    "acer": (27, "Acer", ["acer tv", "acer google tv", "acer i series"]),
}

BRAND_CANONICAL_MAP = {
    "lg_electronics": ("lg", "LG"),
    "goldstar": ("goldstar", "GoldStar"),
    "hewlett_packard": ("hp", "HP"),
    "bang_olufsen": ("bang_olufsen", "Bang & Olufsen"),
    "b_o": ("bang_olufsen", "Bang & Olufsen"),
    "jvc_victor": ("jvc", "JVC"),
    "matsushita": ("panasonic", "Panasonic"),
    "mi": ("xiaomi", "Xiaomi"),
    "xiaomi_mi": ("xiaomi", "Xiaomi"),
    "chang_hong": ("changhong", "Changhong"),
    "sky_worth": ("skyworth", "Skyworth"),
}

EXCLUDED_BRAND_SLUGS = {
    "2wire",
    "3com",
    "adaptec",
    "arcam",
    "atlanta_dth",
    "avermedia",
    "azbox",
    "bose",
    "canalsat",
    "compro",
    "creative",
    "directv",
    "dish_network",
    "dream_multimedia",
    "echostar",
    "fetch",
    "free",
    "humax",
    "leadtek",
    "logitech",
    "microsoft",
    "apple",
    "motorola",
    "nvidia",
    "pace",
    "panasat",
    "pansat",
    "pctv",
    "scientific_atlanta",
    "starhub",
    "starsat",
    "streamzap",
    "technisat",
    "technotrend",
    "telekom",
    "telenet",
    "terratec",
    "time_warner_cable",
    "tivo",
    "topfield",
    "twinhan",
    "viewsat",
    "wbox",
    "yamaha",
    "yes",
}

NON_TV_MODEL_REGEX = re.compile(
    r"(dvd|vcr|cdplayer|bluray|blu-ray|amplifier|receiver|digibox|freebox|settop|aircon|projector|camcorder|soundbar|soundbridge|xbox|playstation|mibox|mi[\s_-]*box)"
    r"|(?:^|[\s_.-])(amp|tuner|sat|dvb|stb|cable|fan|camera|tape|deck|laserdisc|hifi|stereo|mce)(?:$|[\s_.-])",
    re.IGNORECASE,
)

MAJOR_TV_BRANDS = {
    "samsung", "lg", "sony", "tcl", "casper", "panasonic", "xiaomi", "coocaa",
    "philips", "sharp", "toshiba", "skyworth", "hisense", "asanzo", "aqua",
    "vsmart", "darling", "iffalcon", "ffalcon", "jvc", "hitachi", "sanyo",
    "vizio", "haier", "changhong", "konka", "pioneer", "rca", "grundig",
    "thomson", "daewoo", "mitsubishi", "aoc", "viewsonic", "benq", "sansui",
    "insignia", "westinghouse", "magnavox", "zenith", "loewe", "goldstar",
    "funai", "sceptre", "polaroid", "element", "akai", "blaupunkt", "telefunken",
    "android", "google_tv", "fire_tv", "roku", "acer",
}

MAX_MAJOR_CODESETS = 120
MAX_MINOR_CODESETS = 12


def slugify_brand(raw: str) -> Tuple[str, str]:
    cleaned = raw.strip().replace("_", " ").replace("-", " ")
    cleaned = re.sub(r"\s+", " ", cleaned)
    slug = re.sub(r"[^a-z0-9]+", "_", cleaned.lower()).strip("_")
    if not slug or slug[0].isdigit():
        slug = f"tv_{slug}" if slug else "unknown_tv"
    if slug in BRAND_CANONICAL_MAP:
        return BRAND_CANONICAL_MAP[slug]
    if slug in POPULAR_VN_BRANDS:
        return slug, POPULAR_VN_BRANDS[slug][1]
    display = cleaned if any(c.isupper() for c in cleaned) else cleaned.title()
    if len(display) <= 3:
        display = display.upper()
    return slug, display


def map_key_name(raw_name: str, allow_open_power: bool = False) -> Optional[str]:
    s = re.sub(r"[^a-z0-9+_-]+", "_", raw_name.strip().lower()).strip("_")
    if s.startswith("key_"):
        s = s[4:]
    s = re.sub(r"_(r|tcl)$", "", s)
    if allow_open_power and s == "open":
        return "POWER"
    if not s or "pip" in s or "discrete" in s or "power_off" in s or "power_on" in s:
        if s in ("power_on", "pwr_on"):
            return None
        if "pip" in s or s in ("power_off", "pwr_off", "standby_off"):
            return None

    exact_digits = {
        "0": "NUM_0", "digit_0": "NUM_0", "digit_0_10": "NUM_0", "num_0": "NUM_0", "zero": "NUM_0",
        "1": "NUM_1", "digit_1": "NUM_1", "num_1": "NUM_1", "one": "NUM_1",
        "2": "NUM_2", "digit_2": "NUM_2", "num_2": "NUM_2", "two": "NUM_2",
        "3": "NUM_3", "digit_3": "NUM_3", "num_3": "NUM_3", "three": "NUM_3",
        "4": "NUM_4", "digit_4": "NUM_4", "num_4": "NUM_4", "four": "NUM_4",
        "5": "NUM_5", "digit_5": "NUM_5", "num_5": "NUM_5", "five": "NUM_5",
        "6": "NUM_6", "digit_6": "NUM_6", "num_6": "NUM_6", "six": "NUM_6",
        "7": "NUM_7", "digit_7": "NUM_7", "num_7": "NUM_7", "seven": "NUM_7",
        "8": "NUM_8", "digit_8": "NUM_8", "num_8": "NUM_8", "eight": "NUM_8",
        "9": "NUM_9", "digit_9": "NUM_9", "num_9": "NUM_9", "nine": "NUM_9",
    }
    if s in exact_digits:
        return exact_digits[s]

    if s in ("power", "pwr", "power_toggle", "standby", "on_off", "power_on_off", "tv_power", "power2", "standby_on"):
        return "POWER"
    if s in ("mute", "muting", "volume_mute", "volume_mute_toggle", "vol_mute", "audio_mute"):
        return "MUTE"
    if s in ("vol+", "vol_up", "volume_up", "volume+", "vol_plus", "volumeup", "volup", "right_vol+", "vol_up_page_up", "vol_more", "vma"):
        return "VOL_UP"
    if s in ("vol-", "vol_dn", "vol_down", "volume_down", "volume-", "vol_minus", "volumedown", "voldown", "vol_less", "vme"):
        return "VOL_DOWN"
    if s in ("ch+", "ch_up", "ch_next", "channel_up", "channel+", "prog+", "prog_up", "program_up", "p+", "chup", "chan_up", "channelup", "ch_page_up"):
        return "CH_UP"
    if s in ("ch-", "ch_dn", "ch_down", "ch_prev", "channel_down", "channel-", "prog-", "prog_down", "program_down", "p-", "chdown", "chan_down", "channeldown", "ch_page_down"):
        return "CH_DOWN"
    if s in ("source", "input", "tv_av", "av", "input_select", "input_select_scroll", "tv_video", "video", "ext", "hdmi", "aux", "av_tv"):
        return "SOURCE"
    if s in ("up", "cursor_up", "dpad_up", "nav_up", "dir_up", "arrow_up", "high"):
        return "DPAD_UP"
    if s in ("down", "dn", "cursor_down", "dpad_down", "nav_down", "dir_down", "arrow_down"):
        return "DPAD_DOWN"
    if s in ("left", "cursor_left", "dpad_left", "nav_left", "dir_left", "arrow_left"):
        return "DPAD_LEFT"
    if s in ("right", "cursor_right", "dpad_right", "nav_right", "dir_right", "arrow_right"):
        return "DPAD_RIGHT"
    if s in ("ok", "enter", "select", "cursor_enter", "cursor_enter_select", "dpad_center", "confirm", "center"):
        return "DPAD_CENTER"
    if s in ("back", "return", "prev_ch", "channel_previous", "last", "recall", "prev", "again", "previous", "last_ch", "q_view"):
        return "BACK"
    if s in ("home", "smart", "smart_hub", "hub", "portal", "internet", "apps", "homee", "mi"):
        return "HOME"
    if s in ("menu", "setup", "settings", "main_menu", "system_menu", "options", "tools", "more", "hamberg", "op"):
        return "MENU"
    if s in ("exit", "cancel", "clear", "quit", "end"):
        return "EXIT"
    return None


def map_decodeir_entry(proto: str, device: int, subdevice: int, obc: int) -> Optional[dict]:
    p = proto.strip()
    p_low = p.lower()
    if p_low in ("nec", "nec1", "nec2"):
        if subdevice < 0 or ((device & 0xFF) ^ (subdevice & 0xFF)) == 0xFF:
            return {"protocol": "NEC", "address": device & 0xFF, "command": obc & 0xFF}
        return {
            "protocol": "NEC_EXT",
            "address": device & 0xFF,
            "subdevice": subdevice & 0xFF,
            "command": obc & 0xFF,
        }
    if p_low in ("necx", "necx1", "necx2", "samsung20"):
        if subdevice >= 0 and (device & 0xFF) == (subdevice & 0xFF):
            return {"protocol": "SAMSUNG32", "address": device & 0xFF, "command": obc & 0xFF}
        spec = {"protocol": "NECX", "address": device & 0xFF, "command": obc & 0xFF}
        if subdevice >= 0:
            spec["subdevice"] = subdevice & 0xFF
        return spec
    if p_low == "samsung32":
        if subdevice >= 0 and (device & 0xFF) != (subdevice & 0xFF):
            return {
                "protocol": "NECX",
                "address": device & 0xFF,
                "subdevice": subdevice & 0xFF,
                "command": obc & 0xFF,
            }
        return {"protocol": "SAMSUNG32", "address": device & 0xFF, "command": obc & 0xFF}
    if p_low in ("sony12", "sirc", "sirc12"):
        return {"protocol": "SONY_SIRC", "address": device & 0x1F, "command": obc & 0x7F, "bitCount": 12}
    if p_low in ("sony15", "sirc15"):
        return {"protocol": "SONY_SIRC", "address": device & 0xFF, "command": obc & 0x7F, "bitCount": 15}
    if p_low in ("sony20", "sirc20"):
        addr20 = (device & 0x1F) | ((max(subdevice, 0) & 0xFF) << 5)
        return {"protocol": "SONY_SIRC", "address": addr20, "command": obc & 0x7F, "bitCount": 20}
    if p_low in ("rc5", "rc5x"):
        cmd = obc & 0x7F
        return {"protocol": "RC5", "address": device & 0x1F, "command": cmd}
    if p_low in ("rc6", "rc6-0-16"):
        return {"protocol": "RC6", "address": device & 0xFF, "command": obc & 0xFF}
    if p_low in ("panasonic", "kaseikyo"):
        # Trong DecodeIR Panasonic: device=128 (0x80 -> genre1=8), subdevice=0..255
        genre1 = ((device >> 4) & 0x0F) if device > 0x0F else (device & 0x0F)
        sub = max(subdevice, 0) & 0xFF
        return {
            "protocol": "KASEIKYO",
            "address": genre1,
            "subdevice": sub,
            "command": obc & 0xFF,
            "oemId": 0x2002,
        }
    if p_low in ("jvc", "jvc{2}"):
        return {"protocol": "JVC", "address": device & 0xFF, "command": obc & 0xFF}
    if p_low in ("sharp", "sharp{1}", "sharp{2}"):
        return {"protocol": "SHARP", "address": device & 0x1F, "command": obc & 0xFF}
    if p_low in ("rca", "rca-38", "rca(old)"):
        return {"protocol": "RCA", "address": device & 0x0F, "command": obc & 0xFF}
    if p_low == "pioneer":
        sub = subdevice if subdevice >= 0 else ((device ^ 0xFF) & 0xFF)
        return {
            "protocol": "NEC_EXT",
            "address": device & 0xFF,
            "subdevice": sub & 0xFF,
            "command": obc & 0xFF,
        }
    return None


def rev_bits(val: int, width: int) -> int:
    out = 0
    for i in range(width):
        if (val >> i) & 1:
            out |= 1 << (width - 1 - i)
    return out


def map_flipper_signal(sig: dict) -> Optional[dict]:
    stype = sig.get("type", "").strip().lower()
    if stype == "raw":
        freq = int(sig.get("frequency", "38000") or "38000")
        tokens = sig.get("data", "").split()
        if not tokens:
            return None
        try:
            nums = [int(x) for x in tokens]
        except ValueError:
            return None
        if any(v <= 0 for v in nums) or len(nums) < 6 or len(nums) > 260:
            return None
        if len(nums) % 2 == 1:
            nums.append(40000)
        return {"protocol": "RAW", "frequencyHz": freq, "rawPattern": nums}

    if stype != "parsed":
        return None
    proto = sig.get("protocol", "").strip()
    addr_bytes = [int(x, 16) for x in sig.get("address", "").split() if len(x) == 2]
    cmd_bytes = [int(x, 16) for x in sig.get("command", "").split() if len(x) == 2]
    if not addr_bytes or not cmd_bytes:
        return None
    while len(addr_bytes) < 4:
        addr_bytes.append(0)
    while len(cmd_bytes) < 4:
        cmd_bytes.append(0)

    b0, b1, b2, b3 = addr_bytes[:4]
    c0, c1, _, _ = cmd_bytes[:4]

    if proto == "NEC":
        return {"protocol": "NEC", "address": b0, "command": c0}
    if proto == "Pioneer":
        sub = b1 if b1 != 0 else ((b0 ^ 0xFF) & 0xFF)
        return {"protocol": "NEC_EXT", "address": b0, "subdevice": sub, "command": c0}
    if proto == "NECext":
        if (b0 ^ b1) == 0xFF and ((c0 ^ c1) == 0xFF or c1 == 0):
            return {"protocol": "NEC", "address": b0, "command": c0}
        cmd_val = (c0 | (c1 << 8)) if (c1 != 0 and (c0 ^ c1) != 0xFF) else c0
        return {"protocol": "NEC_EXT", "address": b0, "subdevice": b1, "command": cmd_val}
    if proto == "NEC42":
        addr13 = (b0 | (b1 << 8)) & 0x1FFF
        return {"protocol": "NEC42", "address": addr13, "command": c0 & 0xFF}
    if proto == "NEC42ext":
        addr26 = (b0 | (b1 << 8) | (b2 << 16) | (b3 << 24)) & 0x3FFFFFF
        cmd16 = (c0 | (c1 << 8)) & 0xFFFF
        return {"protocol": "NEC42_EXT", "address": addr26, "command": cmd16}
    if proto == "Samsung32":
        return {"protocol": "SAMSUNG32", "address": b0, "command": c0}
    if proto == "SIRC":
        return {"protocol": "SONY_SIRC", "address": b0 & 0x1F, "command": c0 & 0x7F, "bitCount": 12}
    if proto == "SIRC15":
        return {"protocol": "SONY_SIRC", "address": b0 & 0xFF, "command": c0 & 0x7F, "bitCount": 15}
    if proto == "SIRC20":
        addr13 = (b0 | (b1 << 8)) & 0x1FFF
        return {"protocol": "SONY_SIRC", "address": addr13, "command": c0 & 0x7F, "bitCount": 20}
    if proto == "RC5":
        return {"protocol": "RC5", "address": b0 & 0x1F, "command": c0 & 0x3F}
    if proto == "RC5X":
        return {"protocol": "RC5", "address": b0 & 0x1F, "command": (c0 & 0x3F) | 0x40}
    if proto == "RC6":
        return {"protocol": "RC6", "address": b0 & 0xFF, "command": c0 & 0xFF}
    if proto == "RCA":
        # Flipper Zero stores RCA 4-bit address and 8-bit command LSB-first; RcaEncoder transmits MSB-first
        return {"protocol": "RCA", "address": rev_bits(b0 & 0x0F, 4), "command": rev_bits(c0 & 0xFF, 8)}
    if proto == "Kaseikyo":
        oem_id = (b2 << 8) | b1
        if oem_id == 0:
            oem_id = 0x2002
        genre1 = (b0 >> 4) & 0x0F
        data_word = (c1 << 8) | c0
        sub8 = (b0 & 0x0F) | ((data_word & 0x0F) << 4)
        cmd8 = ((data_word >> 4) & 0x3F) | ((b3 & 0x03) << 6)
        return {
            "protocol": "KASEIKYO",
            "address": genre1,
            "subdevice": sub8,
            "command": cmd8,
            "oemId": oem_id,
        }
    return None


def key_spec_token(spec: Optional[dict]) -> Tuple:
    if not spec:
        return ("NONE",)
    proto = spec.get("protocol", "")
    if proto == "RAW":
        return ("RAW", spec.get("frequencyHz", 38000), tuple(spec.get("rawPattern") or []))
    if proto == "PRONTO_HEX":
        return ("PRONTO_HEX", spec.get("prontoHex") or "")
    return (
        proto,
        spec.get("address", 0),
        spec.get("subdevice", -1),
        spec.get("command", 0),
        spec.get("bitCount", 0),
    )


def power_vol_signature(keys: Dict[str, dict]) -> Tuple:
    return (key_spec_token(keys.get("POWER")), key_spec_token(keys.get("VOL_UP")))


def full_keymap_signature(keys: Dict[str, dict]) -> Tuple:
    return tuple((k, key_spec_token(keys[k])) for k in VALID_TV_KEYS if k in keys)


def is_sane_keymap(keys: Dict[str, dict]) -> bool:
    if "POWER" not in keys or len(keys) < 4:
        return False
    unique_signals = {key_spec_token(v) for v in keys.values()}
    if len(unique_signals) < max(3, (len(keys) + 1) // 2):
        return False
    # POWER, VOL_UP, MUTE không được mang cùng một tín hiệu y hệt nhau
    core = [key_spec_token(keys[k]) for k in ("POWER", "VOL_UP", "MUTE") if k in keys]
    if len(set(core)) != len(core):
        return False
    return True


def codeset_signature(keys: Dict[str, dict]) -> Tuple:
    return (
        key_spec_token(keys.get("POWER")),
        key_spec_token(keys.get("VOL_UP")),
        key_spec_token(keys.get("CH_UP")),
    )


def dominant_protocol(keys: Dict[str, dict]) -> str:
    if "POWER" in keys:
        return keys["POWER"]["protocol"]
    counts = collections.Counter(v["protocol"] for v in keys.values())
    return counts.most_common(1)[0][0]


def ingest_legacy_json(brands: Dict[str, dict]) -> None:
    if not BASELINE_JSON_FILE.exists():
        return
    data = json.loads(BASELINE_JSON_FILE.read_text(encoding="utf-8"))
    for b in data:
        slug, display = slugify_brand(b["brandName"])
        entry = brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})
        for cs in b.get("codeSets", []):
            keys = {}
            for k, spec in cs.get("keys", {}).items():
                if k in VALID_TV_KEY_SET:
                    clean_spec = {"protocol": spec["protocol"], "address": spec.get("address", 0), "command": spec.get("command", 0)}
                    if spec.get("protocol") == "SONY_SIRC":
                        clean_spec["bitCount"] = spec.get("bitCount", 12)
                    keys[k] = clean_spec
            if "POWER" in keys and len(keys) >= 3:
                entry["candidates"].append((cs.get("label", display), keys, 100))


def ingest_probonopd_irdb(src_dir: Path, brands: Dict[str, dict]) -> None:
    codes_root = src_dir / "irdb-master" / "codes"
    if not codes_root.exists():
        return
    tv_type_keywords = ("tv", "plasma", "lcd", "led_tv", "monitor", "display")
    for csv_path in sorted(codes_root.glob("*/*/*.csv")):
        rel = csv_path.relative_to(codes_root).parts
        raw_brand, dev_type, fname = rel[0], rel[1], csv_path.stem
        dt_low = dev_type.lower()
        if not any(k in dt_low for k in tv_type_keywords):
            continue
        if any(bad in dt_low for bad in ("box", "tuner", "sat", "projector", "lift", "strip", "curtain", "apple", "win")):
            continue
        slug, display = slugify_brand(raw_brand)
        if slug in EXCLUDED_BRAND_SLUGS:
            continue
        keys: Dict[str, dict] = {}
        try:
            with csv_path.open("r", encoding="utf-8", errors="ignore") as fp:
                for row in csv.DictReader(fp):
                    fn = (row.get("functionname") or "").strip()
                    tv_key = map_key_name(fn)
                    if not tv_key or tv_key in keys:
                        continue
                    proto = (row.get("protocol") or "").strip()
                    dev = int(row.get("device") or -1)
                    sub = int(row.get("subdevice") or -1)
                    obc = int(row.get("function") or -1)
                    if dev < 0 or obc < 0:
                        continue
                    spec = map_decodeir_entry(proto, dev, sub, obc)
                    if spec:
                        keys[tv_key] = spec
        except Exception:
            continue
        if "POWER" in keys and len(keys) >= 4:
            proto_label = dominant_protocol(keys)
            label = f"{display} IRDB ({fname} • {proto_label})"
            brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})[
                "candidates"
            ].append((label, keys, 50))


def parse_flipper_ir_keys(ir_path: Path, allow_open_power: bool = False) -> Dict[str, dict]:
    if not ir_path.exists():
        return {}
    text = ir_path.read_text(encoding="utf-8", errors="ignore")
    first_two = [ln.strip() for ln in text.splitlines()[:2]]
    if len(first_two) < 2 or first_two[0] != "Filetype: IR signals file":
        return {}
    keys: Dict[str, dict] = {}
    current: Dict[str, str] = {}
    for line in text.splitlines() + ["#"]:
        line = line.strip()
        if line.startswith("#"):
            if "name" in current:
                tv_key = map_key_name(current["name"], allow_open_power=allow_open_power)
                if tv_key and tv_key not in keys:
                    spec = map_flipper_signal(current)
                    if spec:
                        keys[tv_key] = spec
            current = {}
        elif ":" in line:
            k, v = line.split(":", 1)
            ks, vs = k.strip(), v.strip()
            if ks == "data" and ks in current:
                current[ks] = f"{current[ks]} {vs}"
            else:
                current[ks] = vs
    return keys


def ingest_flipper_irdb(tv_root: Path, brands: Dict[str, dict], weight: int = 60) -> None:
    if not tv_root.exists():
        return
    for ir_path in sorted(tv_root.rglob("*.ir")):
        rel_parts = ir_path.relative_to(tv_root).parts
        if not rel_parts:
            continue
        raw_brand = rel_parts[0]
        if raw_brand.startswith("_"):
            continue
        slug, display = slugify_brand(raw_brand)
        if slug in EXCLUDED_BRAND_SLUGS:
            continue
        if NON_TV_MODEL_REGEX.search(ir_path.stem):
            continue
        keys = parse_flipper_ir_keys(ir_path)
        if "POWER" in keys and len(keys) >= 4:
            model = ir_path.stem.replace("_", " ").strip()
            proto_label = dominant_protocol(keys)
            label = f"{model} ({proto_label})"
            brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})[
                "candidates"
            ].append((label, keys, weight))


def ingest_irplus_tv(src_dir: Path, brands: Dict[str, dict]) -> None:
    irplus_root = src_dir / "irplus-codes" / "codes"
    if not irplus_root.exists():
        return
    for xml_path in sorted(irplus_root.rglob("*.*")):
        if xml_path.suffix.lower() not in (".xml", ".irplus"):
            continue
        if NON_TV_MODEL_REGEX.search(xml_path.stem):
            continue
        try:
            root = ET.parse(xml_path).getroot()
        except Exception:
            continue
        for dev_el in root.findall("device"):
            manuf = (dev_el.attrib.get("manufacturer") or "").strip()
            model = (dev_el.attrib.get("model") or xml_path.stem).strip()
            fmt = (dev_el.attrib.get("format") or "").strip().upper()
            if not manuf or NON_TV_MODEL_REGEX.search(model):
                continue
            slug, display = slugify_brand(manuf)
            if slug in EXCLUDED_BRAND_SLUGS or slug not in MAJOR_TV_BRANDS:
                continue
            keys: Dict[str, dict] = {}
            for btn in dev_el.findall("button"):
                raw_lbl = (btn.attrib.get("alt") or btn.attrib.get("label") or "").strip()
                tv_key = map_key_name(raw_lbl)
                if not tv_key or tv_key in keys or not btn.text:
                    continue
                payload = btn.text.strip()
                spec = None
                if fmt == "WINLIRC_NEC1":
                    parts = [p for p in payload.split() if p.lower().startswith("0x")]
                    if len(parts) == 2:
                        w0, w1 = int(parts[0], 16), int(parts[1], 16)
                        a = rev_bits((w0 >> 8) & 0xFF, 8)
                        sub = rev_bits(w0 & 0xFF, 8)
                        c = rev_bits((w1 >> 8) & 0xFF, 8)
                        if (a ^ sub) == 0xFF:
                            spec = {"protocol": "NEC", "address": a, "command": c}
                        else:
                            spec = {"protocol": "NEC_EXT", "address": a, "subdevice": sub, "command": c}
                elif fmt == "WINLIRC_RC5" and payload.lower().startswith("0x"):
                    v = int(payload, 16)
                    addr5 = (v >> 6) & 0x1F
                    cmd6 = v & 0x3F
                    is_rc5x = (v & 0x1000) == 0
                    spec = {"protocol": "RC5", "address": addr5, "command": cmd6 | (0x40 if is_rc5x else 0)}
                if spec:
                    keys[tv_key] = spec
            if "POWER" in keys and ("VOL_UP" in keys or "VOL_DOWN" in keys) and ("CH_UP" in keys or "CH_DOWN" in keys):
                proto_label = dominant_protocol(keys)
                brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})[
                    "candidates"
                ].append((f"{display} {model} ({proto_label})", keys, 85))


def is_valid_pronto_0000(ccf_text: str) -> Optional[str]:
    tokens = ccf_text.strip().split()
    if len(tokens) < 8 or len(tokens) > 180 or tokens[0] != "0000":
        return None
    try:
        vals = [int(t, 16) for t in tokens]
    except ValueError:
        return None
    if any(v < 0 or v > 0xFFFF for v in vals) or vals[1] == 0:
        return None
    expected_len = 4 + 2 * (vals[2] + vals[3])
    if len(vals) != expected_len or (vals[2] + vals[3]) == 0:
        return None
    # Bắt buộc các chu kỳ burst phải > 0 để khớp ProntoHexDecoder
    if any(v == 0 for v in vals[4:]):
        return None
    return " ".join(f"{v:04X}" for v in vals)


def ingest_lirc_xml(src_dir: Path, brands: Dict[str, dict]) -> None:
    lirc_root = src_dir / "lirc-remotes-xml"
    if not lirc_root.exists():
        return
    for xml_path in sorted(lirc_root.glob("*/*.xml")):
        raw_brand = xml_path.parent.name
        if raw_brand.lower() in ("generic", "other", "unknown", "ira", "irman", "atiusb", "hauppauge"):
            continue
        slug, display = slugify_brand(raw_brand)
        if slug in EXCLUDED_BRAND_SLUGS:
            continue
        if NON_TV_MODEL_REGEX.search(xml_path.stem):
            continue
        try:
            root = ET.parse(xml_path).getroot()
        except Exception:
            continue
        for rem in root.findall("remote"):
            rem_name = (rem.attrib.get("name") or xml_path.stem).strip()
            if rem_name.lower() in ("test", "lircd.conf", "unknown"):
                rem_name = xml_path.stem
            if NON_TV_MODEL_REGEX.search(rem_name):
                continue
            # Bỏ qua đầu đĩa nếu có tổ hợp PLAY + STOP + EJECT/OPEN
            raw_code_names = {(c.attrib.get("name") or "").upper() for c in rem.findall("code")}
            if "KEY_EJECTCD" in raw_code_names or "KEY_EJECTCLOSECD" in raw_code_names:
                continue
            keys: Dict[str, dict] = {}
            for code_el in rem.findall("code"):
                cname = code_el.attrib.get("name") or ""
                tv_key = map_key_name(cname)
                if not tv_key or tv_key in keys:
                    continue
                spec = None
                dec = code_el.find("decoding")
                if dec is not None:
                    proto = dec.attrib.get("protocol") or ""
                    try:
                        dev = int(dec.attrib.get("device", "-1"))
                        sub = int(dec.attrib.get("subdevice", "-1"))
                        obc = int(dec.attrib.get("obc", "-1"))
                    except ValueError:
                        dev, sub, obc = -1, -1, -1
                    if dev >= 0 and obc >= 0:
                        spec = map_decodeir_entry(proto, dev, sub, obc)
                if spec is None:
                    ccf_el = code_el.find("ccf")
                    if ccf_el is not None and ccf_el.text:
                        valid_ccf = is_valid_pronto_0000(ccf_el.text)
                        if valid_ccf:
                            spec = {"protocol": "PRONTO_HEX", "prontoHex": valid_ccf}
                if spec:
                    keys[tv_key] = spec
            has_vol = "VOL_UP" in keys or "VOL_DOWN" in keys
            has_ch = "CH_UP" in keys or "CH_DOWN" in keys
            if "POWER" in keys and has_vol and has_ch and len(keys) >= 5:
                proto_label = dominant_protocol(keys)
                label = f"{display} {rem_name} ({proto_label})"
                brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})[
                    "candidates"
                ].append((label, keys, 40))


def build_nec_chassis_keys(proto: str, addr: int, sub: Optional[int], key_cmd_map: Dict[str, int]) -> Dict[str, dict]:
    cmds = list(key_cmd_map.values())
    assert len(set(cmds)) == len(cmds), f"Duplicate command in chassis map: {key_cmd_map}"
    out: Dict[str, dict] = {}
    for k, cmd in key_cmd_map.items():
        spec: dict = {"protocol": proto, "address": addr, "command": cmd}
        if sub is not None:
            spec["subdevice"] = sub
        out[k] = spec
    return out


def ingest_vietnam_regional_tv_brands(brands: Dict[str, dict]) -> None:
    """
    Bổ sung các bộ mã chassis chuẩn thực tế (MStar / Realtek / MediaTek Android TV / Skyworth / Changhong / TCL OEM)
    cho các thương hiệu TV phổ biến tại thị trường Việt Nam & Đông Nam Á.
    """
    mstar_00ff = build_nec_chassis_keys(
        "NEC",
        0x00,
        None,
        {
            "POWER": 0x45, "SOURCE": 0x47, "MUTE": 0x46,
            "VOL_UP": 0x15, "VOL_DOWN": 0x07, "CH_UP": 0x09, "CH_DOWN": 0x44,
            "DPAD_UP": 0x40, "DPAD_DOWN": 0x19, "DPAD_LEFT": 0x0D, "DPAD_RIGHT": 0x0C, "DPAD_CENTER": 0x18,
            "BACK": 0x1C, "HOME": 0x43, "MENU": 0x04, "EXIT": 0x1D,
            "NUM_0": 0x08, "NUM_1": 0x16, "NUM_2": 0x1E, "NUM_3": 0x5E, "NUM_4": 0x0A,
            "NUM_5": 0x1B, "NUM_6": 0x5A, "NUM_7": 0x42, "NUM_8": 0x52, "NUM_9": 0x4A,
        },
    )
    mstar_04fb = build_nec_chassis_keys(
        "NEC",
        0x04,
        None,
        {
            "POWER": 0x08, "SOURCE": 0x0B, "MUTE": 0x09,
            "VOL_UP": 0x02, "VOL_DOWN": 0x03, "CH_UP": 0x00, "CH_DOWN": 0x01,
            "DPAD_UP": 0x40, "DPAD_DOWN": 0x41, "DPAD_LEFT": 0x07, "DPAD_RIGHT": 0x06, "DPAD_CENTER": 0x44,
            "BACK": 0x28, "HOME": 0x7C, "MENU": 0x43, "EXIT": 0x5B,
            "NUM_0": 0x10, "NUM_1": 0x11, "NUM_2": 0x12, "NUM_3": 0x13, "NUM_4": 0x14,
            "NUM_5": 0x15, "NUM_6": 0x16, "NUM_7": 0x17, "NUM_8": 0x18, "NUM_9": 0x19,
        },
    )
    realtek_807f = build_nec_chassis_keys(
        "NEC",
        0x80,
        None,
        {
            "POWER": 0x12, "SOURCE": 0x01, "MUTE": 0x10,
            "VOL_UP": 0x1A, "VOL_DOWN": 0x1E, "CH_UP": 0x1B, "CH_DOWN": 0x1F,
            "DPAD_UP": 0x05, "DPAD_DOWN": 0x06, "DPAD_LEFT": 0x07, "DPAD_RIGHT": 0x08, "DPAD_CENTER": 0x09,
            "BACK": 0x0A, "HOME": 0x11, "MENU": 0x04, "EXIT": 0x1D,
            "NUM_0": 0x00, "NUM_1": 0x21, "NUM_2": 0x22, "NUM_3": 0x23, "NUM_4": 0x24,
            "NUM_5": 0x25, "NUM_6": 0x26, "NUM_7": 0x27, "NUM_8": 0x28, "NUM_9": 0x29,
        },
    )
    skyworth_0e0e = build_nec_chassis_keys(
        "NECX",
        0x0E,
        0x0E,
        {
            "POWER": 0x0C, "SOURCE": 0x0F, "MUTE": 0x0D,
            "VOL_UP": 0x10, "VOL_DOWN": 0x11, "CH_UP": 0x20, "CH_DOWN": 0x21,
            "DPAD_UP": 0x42, "DPAD_DOWN": 0x43, "DPAD_LEFT": 0x44, "DPAD_RIGHT": 0x45, "DPAD_CENTER": 0x46,
            "BACK": 0x47, "HOME": 0x54, "MENU": 0x3B, "EXIT": 0x48,
            "NUM_0": 0x00, "NUM_1": 0x01, "NUM_2": 0x02, "NUM_3": 0x03, "NUM_4": 0x04,
            "NUM_5": 0x05, "NUM_6": 0x06, "NUM_7": 0x07, "NUM_8": 0x08, "NUM_9": 0x09,
        },
    )
    changhong_40bf = build_nec_chassis_keys(
        "NEC",
        0x40,
        None,
        {
            "POWER": 0x12, "SOURCE": 0x0B, "MUTE": 0x10,
            "VOL_UP": 0x1A, "VOL_DOWN": 0x1E, "CH_UP": 0x1B, "CH_DOWN": 0x1F,
            "DPAD_UP": 0x19, "DPAD_DOWN": 0x1D, "DPAD_LEFT": 0x46, "DPAD_RIGHT": 0x47, "DPAD_CENTER": 0x0D,
            "BACK": 0x48, "HOME": 0x54, "MENU": 0x14, "EXIT": 0x1C,
            "NUM_0": 0x00, "NUM_1": 0x01, "NUM_2": 0x02, "NUM_3": 0x03, "NUM_4": 0x04,
            "NUM_5": 0x05, "NUM_6": 0x06, "NUM_7": 0x07, "NUM_8": 0x08, "NUM_9": 0x09,
        },
    )

    vn_profiles = [
        ("casper", "Casper", [
            ("Casper Android TV / Google TV (NEC 0x80)", realtek_807f),
            ("Casper Smart TV Chassis MStar (NEC 0x40)", changhong_40bf),
            ("Casper LED TV (NEC 0x00)", mstar_00ff),
        ]),
        ("coocaa", "Coocaa", [
            ("Coocaa / Skyworth Coolita & Google TV (NECx 0x0E)", skyworth_0e0e),
            ("Coocaa Android TV (NEC 0x80)", realtek_807f),
        ]),
        ("skyworth", "Skyworth", [
            ("Skyworth Smart / Android TV (NECx 0x0E)", skyworth_0e0e),
            ("Skyworth LED TV (NEC 0x40)", changhong_40bf),
        ]),
        ("asanzo", "Asanzo", [
            ("Asanzo LED / Smart TV (MStar NEC 0x00)", mstar_00ff),
            ("Asanzo Android TV (NEC 0x80)", realtek_807f),
            ("Asanzo Chassis 0x04 (NEC 0x04)", mstar_04fb),
        ]),
        ("aqua", "Aqua", [
            ("Aqua / Haier Android TV (NEC 0x40)", changhong_40bf),
            ("Aqua LED TV (NEC 0x80)", realtek_807f),
        ]),
        ("vsmart", "Vsmart", [
            ("Vsmart Android TV 4K (NEC 0x80)", realtek_807f),
            ("Vsmart TV (NEC 0x04)", mstar_04fb),
        ]),
        ("darling", "Darling", [
            ("Darling Smart / LED TV (NEC 0x00)", mstar_00ff),
            ("Darling TV Chassis 0x40 (NEC 0x40)", changhong_40bf),
        ]),
        ("iffalcon", "iFFALCON", [
            ("iFFALCON / TCL Google TV (RCA 56kHz)", {
                "POWER": {"protocol": "RCA", "address": 0x0F, "command": 0x2A},
                "SOURCE": {"protocol": "RCA", "address": 0x0F, "command": 0x13},
                "MUTE": {"protocol": "RCA", "address": 0x0F, "command": 0x3F},
                "VOL_UP": {"protocol": "RCA", "address": 0x0F, "command": 0x2F},
                "VOL_DOWN": {"protocol": "RCA", "address": 0x0F, "command": 0x2E},
                "CH_UP": {"protocol": "RCA", "address": 0x0F, "command": 0x2D},
                "CH_DOWN": {"protocol": "RCA", "address": 0x0F, "command": 0x2C},
                "DPAD_UP": {"protocol": "RCA", "address": 0x0F, "command": 0x59},
                "DPAD_DOWN": {"protocol": "RCA", "address": 0x0F, "command": 0x58},
                "DPAD_LEFT": {"protocol": "RCA", "address": 0x0F, "command": 0x57},
                "DPAD_RIGHT": {"protocol": "RCA", "address": 0x0F, "command": 0x56},
                "DPAD_CENTER": {"protocol": "RCA", "address": 0x0F, "command": 0xF4},
                "BACK": {"protocol": "RCA", "address": 0x0F, "command": 0xE2},
                "HOME": {"protocol": "RCA", "address": 0x0F, "command": 0xF7},
                "MENU": {"protocol": "RCA", "address": 0x0F, "command": 0x38},
                "EXIT": {"protocol": "RCA", "address": 0x0F, "command": 0xE3},
            }),
            ("iFFALCON Android TV (NEC 0x40)", changhong_40bf),
        ]),
        ("android", "Android", [
            ("Android TV Realtek Chassis (NEC 0x80)", realtek_807f),
            ("Android TV MStar Chassis (NEC 0x00)", mstar_00ff),
            ("Android TV MStar 0x04 (NEC 0x04)", mstar_04fb),
            ("Android TV Skyworth OEM (NECx 0x0E)", skyworth_0e0e),
        ]),
        ("google_tv", "Google TV", [
            ("TCL / iFFALCON Google TV (RCA 56kHz)", {
                "POWER": {"protocol": "RCA", "address": 0x0F, "command": 0x2A},
                "SOURCE": {"protocol": "RCA", "address": 0x0F, "command": 0x13},
                "MUTE": {"protocol": "RCA", "address": 0x0F, "command": 0x3F},
                "VOL_UP": {"protocol": "RCA", "address": 0x0F, "command": 0x2F},
                "VOL_DOWN": {"protocol": "RCA", "address": 0x0F, "command": 0x2E},
                "CH_UP": {"protocol": "RCA", "address": 0x0F, "command": 0x2D},
                "CH_DOWN": {"protocol": "RCA", "address": 0x0F, "command": 0x2C},
                "DPAD_UP": {"protocol": "RCA", "address": 0x0F, "command": 0x59},
                "DPAD_DOWN": {"protocol": "RCA", "address": 0x0F, "command": 0x58},
                "DPAD_LEFT": {"protocol": "RCA", "address": 0x0F, "command": 0x57},
                "DPAD_RIGHT": {"protocol": "RCA", "address": 0x0F, "command": 0x56},
                "DPAD_CENTER": {"protocol": "RCA", "address": 0x0F, "command": 0xF4},
                "BACK": {"protocol": "RCA", "address": 0x0F, "command": 0xE2},
                "HOME": {"protocol": "RCA", "address": 0x0F, "command": 0xF7},
                "MENU": {"protocol": "RCA", "address": 0x0F, "command": 0x38},
                "EXIT": {"protocol": "RCA", "address": 0x0F, "command": 0xE3},
            }),
            ("Sony BRAVIA Google TV (SIRC 12-bit)", {
                "POWER": {"protocol": "SONY_SIRC", "address": 1, "command": 21, "bitCount": 12},
                "SOURCE": {"protocol": "SONY_SIRC", "address": 1, "command": 37, "bitCount": 12},
                "MUTE": {"protocol": "SONY_SIRC", "address": 1, "command": 20, "bitCount": 12},
                "VOL_UP": {"protocol": "SONY_SIRC", "address": 1, "command": 18, "bitCount": 12},
                "VOL_DOWN": {"protocol": "SONY_SIRC", "address": 1, "command": 19, "bitCount": 12},
                "CH_UP": {"protocol": "SONY_SIRC", "address": 1, "command": 16, "bitCount": 12},
                "CH_DOWN": {"protocol": "SONY_SIRC", "address": 1, "command": 17, "bitCount": 12},
                "DPAD_UP": {"protocol": "SONY_SIRC", "address": 1, "command": 116, "bitCount": 12},
                "DPAD_DOWN": {"protocol": "SONY_SIRC", "address": 1, "command": 117, "bitCount": 12},
                "DPAD_LEFT": {"protocol": "SONY_SIRC", "address": 1, "command": 52, "bitCount": 12},
                "DPAD_RIGHT": {"protocol": "SONY_SIRC", "address": 1, "command": 51, "bitCount": 12},
                "DPAD_CENTER": {"protocol": "SONY_SIRC", "address": 1, "command": 101, "bitCount": 12},
                "BACK": {"protocol": "SONY_SIRC", "address": 30, "command": 35, "bitCount": 15},
                "HOME": {"protocol": "SONY_SIRC", "address": 1, "command": 96, "bitCount": 12},
                "MENU": {"protocol": "SONY_SIRC", "address": 30, "command": 54, "bitCount": 15},
            }),
            ("Philips Google TV (RC6 Mode 0)", {
                "POWER": {"protocol": "RC6", "address": 0, "command": 0x0C},
                "SOURCE": {"protocol": "RC6", "address": 0, "command": 0x38},
                "MUTE": {"protocol": "RC6", "address": 0, "command": 0x0D},
                "VOL_UP": {"protocol": "RC6", "address": 0, "command": 0x10},
                "VOL_DOWN": {"protocol": "RC6", "address": 0, "command": 0x11},
                "CH_UP": {"protocol": "RC6", "address": 0, "command": 0x20},
                "CH_DOWN": {"protocol": "RC6", "address": 0, "command": 0x21},
                "DPAD_UP": {"protocol": "RC6", "address": 0, "command": 0x58},
                "DPAD_DOWN": {"protocol": "RC6", "address": 0, "command": 0x59},
                "DPAD_LEFT": {"protocol": "RC6", "address": 0, "command": 0x5A},
                "DPAD_RIGHT": {"protocol": "RC6", "address": 0, "command": 0x5B},
                "DPAD_CENTER": {"protocol": "RC6", "address": 0, "command": 0x5C},
                "BACK": {"protocol": "RC6", "address": 0, "command": 0x0A},
                "HOME": {"protocol": "RC6", "address": 0, "command": 0x54},
                "MENU": {"protocol": "RC6", "address": 0, "command": 0x40},
            }),
            ("Google TV Realtek / Hisense / Casper (NEC 0x80)", realtek_807f),
            ("Google TV Skyworth / Coocaa (NECx 0x0E)", skyworth_0e0e),
            ("Google TV Haier / Changhong OEM (NEC 0x40)", changhong_40bf),
        ]),
        ("acer", "Acer", [
            ("Acer Google TV I-Series / V-Series (NEC 0x80)", realtek_807f),
            ("Acer Android TV MStar (NEC 0x00)", mstar_00ff),
            ("Acer Smart LED TV (NEC 0x04)", mstar_04fb),
        ]),
        ("roku", "Roku", [
            ("Roku TV Standard TCL / Hisense / Onn (NEC_EXT 0xEAC7)", {
                "POWER": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x17},
                "MUTE": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x20},
                "VOL_UP": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x0F},
                "VOL_DOWN": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x10},
                "DPAD_UP": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x19},
                "DPAD_DOWN": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x33},
                "DPAD_LEFT": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x1E},
                "DPAD_RIGHT": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x2D},
                "DPAD_CENTER": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x2A},
                "BACK": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x66},
                "HOME": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x03},
                "MENU": {"protocol": "NEC_EXT", "address": 0xEA, "subdevice": 0xC7, "command": 0x61},
            }),
        ]),
        ("fire_tv", "Fire TV", [
            ("Amazon Fire TV Omni Series 4K (NEC_EXT 0x027D)", {
                "POWER": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x46},
                "HOME": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x9F},
                "MENU": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x45},
                "BACK": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x0D},
                "VOL_UP": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x0C},
                "VOL_DOWN": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x19},
                "MUTE": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4C},
                "DPAD_UP": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x48},
                "DPAD_DOWN": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4D},
                "DPAD_LEFT": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4E},
                "DPAD_RIGHT": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x49},
                "DPAD_CENTER": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4A},
                "CH_UP": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x0F},
                "CH_DOWN": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x5A},
            }),
            ("Insignia / Toshiba Fire TV Edition (NEC 0x05)", {
                "POWER": {"protocol": "NEC", "address": 0x05, "command": 0x1C},
                "SOURCE": {"protocol": "NEC", "address": 0x05, "command": 0x03},
                "MUTE": {"protocol": "NEC", "address": 0x05, "command": 0x12},
                "VOL_UP": {"protocol": "NEC", "address": 0x05, "command": 0x10},
                "VOL_DOWN": {"protocol": "NEC", "address": 0x05, "command": 0x11},
                "CH_UP": {"protocol": "NEC", "address": 0x05, "command": 0x0E},
                "CH_DOWN": {"protocol": "NEC", "address": 0x05, "command": 0x0F},
                "DPAD_UP": {"protocol": "NEC", "address": 0x05, "command": 0x40},
                "DPAD_DOWN": {"protocol": "NEC", "address": 0x05, "command": 0x41},
                "DPAD_LEFT": {"protocol": "NEC", "address": 0x05, "command": 0x07},
                "DPAD_RIGHT": {"protocol": "NEC", "address": 0x05, "command": 0x06},
                "DPAD_CENTER": {"protocol": "NEC", "address": 0x05, "command": 0x44},
                "BACK": {"protocol": "NEC", "address": 0x05, "command": 0x28},
                "HOME": {"protocol": "NEC", "address": 0x05, "command": 0x7C},
                "MENU": {"protocol": "NEC", "address": 0x05, "command": 0x43},
            }),
        ]),
    ]

    for slug, display, sets in vn_profiles:
        entry = brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})
        for label, keys in sets:
            entry["candidates"].append((label, keys, 90))


def ingest_streaming_platform_ir(src_dir: Path, brands: Dict[str, dict]) -> None:
    platform_globs = [
        ("roku", "Roku", "Flipper-IRDB-main/Streaming_Devices/Roku/*.ir", 75),
        ("roku", "Roku", "Flipper-IRDB-main/TVs/*/*[Rr]oku*.ir", 72),
        ("fire_tv", "Fire TV", "Flipper-IRDB-main/Streaming_Devices/Amazon/*.ir", 75),
        ("fire_tv", "Fire TV", "Flipper-IRDB-main/TVs/Amazon*/*.ir", 80),
        ("fire_tv", "Fire TV", "Flipper-IRDB-main/TVs/*/*[Ff]ire*.ir", 72),
        ("android", "Android", "Flipper-IRDB-main/Streaming_Devices/Mecool/*.ir", 75),
        ("android", "Android", "Flipper-IRDB-main/Streaming_Devices/Bqeel/*.ir", 70),
        ("android", "Android", "Flipper-IRDB-main/Streaming_Devices/Formuler/*.ir", 70),
        ("android", "Android", "Flipper-IRDB-main/TVs/*/*Android*.ir", 72),
    ]
    for slug, display, rel_glob, weight in platform_globs:
        entry = brands.setdefault(slug, {"brandId": slug, "brandName": display, "candidates": []})
        for ir_path in sorted(src_dir.glob(rel_glob)):
            if NON_TV_MODEL_REGEX.search(ir_path.stem):
                continue
            keys = parse_flipper_ir_keys(ir_path)
            if "POWER" in keys and len(keys) >= 4:
                model = ir_path.stem.replace("_", " ").strip()
                proto_label = dominant_protocol(keys)
                entry["candidates"].append((f"{model} ({proto_label})", keys, weight))


def ingest_tcl_and_xiaomi_deep(src_dir: Path, brands: Dict[str, dict]) -> None:
    """
    Bổ sung chuyên sâu đầy đủ các thế hệ mã hồng ngoại thực tế cho TCL và Xiaomi / Redmi TV:
    - Xiaomi 20-bit 4-ary (XIAOMI 37.9kHz) bản Quốc tế / Việt Nam 26 phím, bản PatchWall, Mi TV 1/2/3/4/4S/P1/Q1/A2/A Pro,
      Redmi Smart TV / Redmi Max (MStar 0x00, 0x04, Realtek 0x80, Changhong 0x40, Skyworth 0x0E, Fire F2 0x027D, TCL Panel RCA_38, DVB RC6).
    - TCL RCA-38 (38kHz lặp 2 khung cho Google TV / Android TV RC902V / RC802V / RC802N / C645 / C745 / P735 / EP640 / S6500),
      TCL Roku TV (0xEAC7, 0x57E3), TCL Realtek/MStar/Changhong/Skyworth, và kho file chụp thực tế Flipper/Thomson/FFALCON.
    """
    # 1. Bộ mã gốc Xiaomi 20-bit 4-ary (XIAOMI) - Full 26 phím
    xm_global_26 = {
        "POWER": {"protocol": "XIAOMI", "address": 0x3C, "command": 0xCC},
        "SOURCE": {"protocol": "XIAOMI", "address": 0x86, "command": 0x01},
        "MUTE": {"protocol": "XIAOMI", "address": 0x86, "command": 0xA1},
        "VOL_UP": {"protocol": "XIAOMI", "address": 0x86, "command": 0x0E},
        "VOL_DOWN": {"protocol": "XIAOMI", "address": 0x86, "command": 0x0F},
        "CH_UP": {"protocol": "XIAOMI", "address": 0x86, "command": 0xAA},
        "CH_DOWN": {"protocol": "XIAOMI", "address": 0x86, "command": 0xAB},
        "DPAD_UP": {"protocol": "XIAOMI", "address": 0x86, "command": 0x05},
        "DPAD_DOWN": {"protocol": "XIAOMI", "address": 0x86, "command": 0x06},
        "DPAD_LEFT": {"protocol": "XIAOMI", "address": 0x86, "command": 0x0B},
        "DPAD_RIGHT": {"protocol": "XIAOMI", "address": 0x86, "command": 0x0C},
        "DPAD_CENTER": {"protocol": "XIAOMI", "address": 0x86, "command": 0x0D},
        "BACK": {"protocol": "XIAOMI", "address": 0x86, "command": 0x07},
        "HOME": {"protocol": "XIAOMI", "address": 0x86, "command": 0x08},
        "MENU": {"protocol": "XIAOMI", "address": 0x86, "command": 0xA4},
        "EXIT": {"protocol": "XIAOMI", "address": 0x86, "command": 0xA2},
        "NUM_0": {"protocol": "XIAOMI", "address": 0x86, "command": 0xCA},
        "NUM_1": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC1},
        "NUM_2": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC2},
        "NUM_3": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC3},
        "NUM_4": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC4},
        "NUM_5": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC5},
        "NUM_6": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC6},
        "NUM_7": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC7},
        "NUM_8": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC8},
        "NUM_9": {"protocol": "XIAOMI", "address": 0x86, "command": 0xC9},
    }
    xm_patchwall = dict(xm_global_26)
    xm_patchwall["MENU"] = {"protocol": "XIAOMI", "address": 0x86, "command": 0x04}

    xm_gen1_vol0a = dict(xm_patchwall)
    xm_gen1_vol0a["VOL_UP"] = {"protocol": "XIAOMI", "address": 0x86, "command": 0x0A}

    xm_power_86 = dict(xm_patchwall)
    xm_power_86["POWER"] = {"protocol": "XIAOMI", "address": 0x86, "command": 0x03}

    # Các bảng chassis OEM thực tế dùng trên Xiaomi / Redmi TV & TCL
    mstar_00 = build_nec_chassis_keys(
        "NEC", 0x00, None,
        {
            "POWER": 0x45, "SOURCE": 0x47, "MUTE": 0x46,
            "VOL_UP": 0x15, "VOL_DOWN": 0x07, "CH_UP": 0x09, "CH_DOWN": 0x44,
            "DPAD_UP": 0x40, "DPAD_DOWN": 0x19, "DPAD_LEFT": 0x0D, "DPAD_RIGHT": 0x0C, "DPAD_CENTER": 0x18,
            "BACK": 0x1C, "HOME": 0x43, "MENU": 0x04, "EXIT": 0x1D,
            "NUM_0": 0x08, "NUM_1": 0x16, "NUM_2": 0x1E, "NUM_3": 0x5E, "NUM_4": 0x0A,
            "NUM_5": 0x1B, "NUM_6": 0x5A, "NUM_7": 0x42, "NUM_8": 0x52, "NUM_9": 0x4A,
        },
    )
    mstar_04 = build_nec_chassis_keys(
        "NEC", 0x04, None,
        {
            "POWER": 0x08, "SOURCE": 0x0B, "MUTE": 0x09,
            "VOL_UP": 0x02, "VOL_DOWN": 0x03, "CH_UP": 0x00, "CH_DOWN": 0x01,
            "DPAD_UP": 0x40, "DPAD_DOWN": 0x41, "DPAD_LEFT": 0x07, "DPAD_RIGHT": 0x06, "DPAD_CENTER": 0x44,
            "BACK": 0x28, "HOME": 0x7C, "MENU": 0x43, "EXIT": 0x5B,
            "NUM_0": 0x10, "NUM_1": 0x11, "NUM_2": 0x12, "NUM_3": 0x13, "NUM_4": 0x14,
            "NUM_5": 0x15, "NUM_6": 0x16, "NUM_7": 0x17, "NUM_8": 0x18, "NUM_9": 0x19,
        },
    )
    realtek_80 = build_nec_chassis_keys(
        "NEC", 0x80, None,
        {
            "POWER": 0x12, "SOURCE": 0x01, "MUTE": 0x10,
            "VOL_UP": 0x1A, "VOL_DOWN": 0x1E, "CH_UP": 0x1B, "CH_DOWN": 0x1F,
            "DPAD_UP": 0x05, "DPAD_DOWN": 0x06, "DPAD_LEFT": 0x07, "DPAD_RIGHT": 0x08, "DPAD_CENTER": 0x09,
            "BACK": 0x0A, "HOME": 0x11, "MENU": 0x04, "EXIT": 0x1D,
            "NUM_0": 0x00, "NUM_1": 0x21, "NUM_2": 0x22, "NUM_3": 0x23, "NUM_4": 0x24,
            "NUM_5": 0x25, "NUM_6": 0x26, "NUM_7": 0x27, "NUM_8": 0x28, "NUM_9": 0x29,
        },
    )
    changhong_40 = build_nec_chassis_keys(
        "NEC", 0x40, None,
        {
            "POWER": 0x12, "SOURCE": 0x0B, "MUTE": 0x10,
            "VOL_UP": 0x1A, "VOL_DOWN": 0x1E, "CH_UP": 0x1B, "CH_DOWN": 0x1F,
            "DPAD_UP": 0x19, "DPAD_DOWN": 0x1D, "DPAD_LEFT": 0x46, "DPAD_RIGHT": 0x47, "DPAD_CENTER": 0x0D,
            "BACK": 0x48, "HOME": 0x54, "MENU": 0x14, "EXIT": 0x1C,
            "NUM_0": 0x00, "NUM_1": 0x01, "NUM_2": 0x02, "NUM_3": 0x03, "NUM_4": 0x04,
            "NUM_5": 0x05, "NUM_6": 0x06, "NUM_7": 0x07, "NUM_8": 0x08, "NUM_9": 0x09,
        },
    )
    skyworth_0e = build_nec_chassis_keys(
        "NECX", 0x0E, 0x0E,
        {
            "POWER": 0x0C, "SOURCE": 0x0F, "MUTE": 0x0D,
            "VOL_UP": 0x10, "VOL_DOWN": 0x11, "CH_UP": 0x20, "CH_DOWN": 0x21,
            "DPAD_UP": 0x42, "DPAD_DOWN": 0x43, "DPAD_LEFT": 0x44, "DPAD_RIGHT": 0x45, "DPAD_CENTER": 0x46,
            "BACK": 0x47, "HOME": 0x54, "MENU": 0x3B, "EXIT": 0x48,
            "NUM_0": 0x00, "NUM_1": 0x01, "NUM_2": 0x02, "NUM_3": 0x03, "NUM_4": 0x04,
            "NUM_5": 0x05, "NUM_6": 0x06, "NUM_7": 0x07, "NUM_8": 0x08, "NUM_9": 0x09,
        },
    )

    # 2. Bộ mã chuẩn TCL RCA-38 (38kHz lặp 2 khung) cho các dòng TCL Google TV / Android TV đời mới
    def build_rca38_map(overrides: Dict[str, int]) -> Dict[str, dict]:
        base = {
            "POWER": 0x2A, "SOURCE": 0xA3, "MUTE": 0x3F,
            "VOL_UP": 0x2F, "VOL_DOWN": 0x2E, "CH_UP": 0x2D, "CH_DOWN": 0x2C,
            "DPAD_UP": 0x59, "DPAD_DOWN": 0x58, "DPAD_LEFT": 0x56, "DPAD_RIGHT": 0x57, "DPAD_CENTER": 0xF4,
            "BACK": 0x27, "HOME": 0xF7, "MENU": 0xEC, "EXIT": 0x06,
            "NUM_0": 0x30, "NUM_1": 0x31, "NUM_2": 0x32, "NUM_3": 0x33, "NUM_4": 0x34,
            "NUM_5": 0x35, "NUM_6": 0x36, "NUM_7": 0x37, "NUM_8": 0x38, "NUM_9": 0x39,
        }
        base.update(overrides)
        return {k: {"protocol": "RCA_38", "address": 0x0F, "command": c} for k, c in base.items()}

    tcl_rc902v_38 = build_rca38_map({})
    tcl_rc802n_38 = build_rca38_map({"HOME": 0x08, "MENU": 0xCF, "BACK": 0xE2, "EXIT": 0xE3, "SOURCE": 0x13})
    tcl_ep640_b8_38 = build_rca38_map({"POWER": 0xB8, "SOURCE": 0x3A, "HOME": 0xEF})
    tcl_ep640_wake_38 = build_rca38_map({"POWER": 0x31, "SOURCE": 0xB7, "NUM_1": 0xB1})
    tcl_eu_thomson_38 = build_rca38_map({"HOME": 0xEE, "MENU": 0x08, "BACK": 0x27})

    tcl_roku_57e3 = {
        "POWER": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x17},
        "MUTE": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x20},
        "VOL_UP": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x0F},
        "VOL_DOWN": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x10},
        "DPAD_UP": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x19},
        "DPAD_DOWN": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x33},
        "DPAD_LEFT": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x1E},
        "DPAD_RIGHT": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x2D},
        "DPAD_CENTER": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x2A},
        "BACK": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x66},
        "HOME": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x03},
        "MENU": {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x61},
    }
    tcl_roku_57e3_alt = dict(tcl_roku_57e3)
    tcl_roku_57e3_alt["POWER"] = {"protocol": "NEC_EXT", "address": 0x57, "subdevice": 0xE3, "command": 0x18}

    xm_fire_f2 = {
        "POWER": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x46},
        "HOME": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x9F},
        "MENU": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x45},
        "BACK": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x0D},
        "VOL_UP": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x0C},
        "VOL_DOWN": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x19},
        "MUTE": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4C},
        "DPAD_UP": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x48},
        "DPAD_DOWN": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4D},
        "DPAD_LEFT": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4E},
        "DPAD_RIGHT": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x49},
        "DPAD_CENTER": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x4A},
        "CH_UP": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x0F},
        "CH_DOWN": {"protocol": "NEC_EXT", "address": 0x02, "subdevice": 0x7D, "command": 0x5A},
    }
    xm_eu_rc6 = {
        "POWER": {"protocol": "RC6", "address": 0, "command": 0x0C},
        "SOURCE": {"protocol": "RC6", "address": 0, "command": 0x38},
        "MUTE": {"protocol": "RC6", "address": 0, "command": 0x0D},
        "VOL_UP": {"protocol": "RC6", "address": 0, "command": 0x10},
        "VOL_DOWN": {"protocol": "RC6", "address": 0, "command": 0x11},
        "CH_UP": {"protocol": "RC6", "address": 0, "command": 0x20},
        "CH_DOWN": {"protocol": "RC6", "address": 0, "command": 0x21},
        "DPAD_UP": {"protocol": "RC6", "address": 0, "command": 0x58},
        "DPAD_DOWN": {"protocol": "RC6", "address": 0, "command": 0x59},
        "DPAD_LEFT": {"protocol": "RC6", "address": 0, "command": 0x5A},
        "DPAD_RIGHT": {"protocol": "RC6", "address": 0, "command": 0x5B},
        "DPAD_CENTER": {"protocol": "RC6", "address": 0, "command": 0x5C},
        "BACK": {"protocol": "RC6", "address": 0, "command": 0x0A},
        "HOME": {"protocol": "RC6", "address": 0, "command": 0x54},
        "MENU": {"protocol": "RC6", "address": 0, "command": 0x40},
    }

    xm_entry = brands.setdefault("xiaomi", {"brandId": "xiaomi", "brandName": "Xiaomi", "candidates": []})
    for lbl, kmap, w in [
        ("Xiaomi Mi TV 4S / P1 / Q1 / A2 / A Pro (XIAOMI 20-bit)", xm_global_26, 110),
        ("Xiaomi Mi TV PatchWall / Mi TV 3/4/5 (XIAOMI 20-bit)", xm_patchwall, 108),
        ("Xiaomi Mi TV 1/2 / Mi Box Classic (XIAOMI Vol 0x0A)", xm_gen1_vol0a, 105),
        ("Xiaomi / Redmi Smart TV Power 0x86 (XIAOMI 20-bit)", xm_power_86, 102),
        ("Redmi Smart TV A-Series MStar (NEC 0x00)", mstar_00, 95),
        ("Xiaomi / Redmi TV MStar 0x04 (NEC 0x04)", mstar_04, 94),
        ("Xiaomi / Redmi Max Changhong OEM (NEC 0x40)", changhong_40, 93),
        ("Xiaomi / Skyworth Panel TV (NECx 0x0E)", skyworth_0e, 92),
        ("Xiaomi TV F2 Series Fire Edition (NEC_EXT 0x027D)", xm_fire_f2, 91),
        ("Xiaomi Mi TV 4A TCL Panel OEM (RCA_38 38kHz)", tcl_rc902v_38, 90),
        ("Xiaomi Mi TV P1 / Q2 Europe DVB (RC6)", xm_eu_rc6, 88),
    ]:
        xm_entry["candidates"].append((lbl, kmap, w))

    # Nạp thêm các file .ir chụp thực tế của Xiaomi (TVs, Streaming_Devices, Box, _Converted_)
    xm_extra_globs = [
        "Flipper-IRDB-main/TVs/Xiaomi/*.ir",
        "Flipper-IRDB-main/Streaming_Devices/Xiaomi/*.ir",
        "Flipper-IRDB-main/_Converted_/IR_Plus/X/XIAOMI/*.ir",
        "flipper-official-irdb/database/categories/Box/Xiaomi/*/*.ir",
    ]
    for g in xm_extra_globs:
        for ir_path in sorted(src_dir.glob(g)):
            keys = parse_flipper_ir_keys(ir_path, allow_open_power=True)
            if "POWER" in keys and len(keys) >= 5:
                model = ir_path.stem.replace("_", " ").strip()
                proto_label = dominant_protocol(keys)
                xm_entry["candidates"].append((f"Xiaomi {model} ({proto_label})", keys, 78))

    tcl_entry = brands.setdefault("tcl", {"brandId": "tcl", "brandName": "TCL", "candidates": []})
    for lbl, kmap, w in [
        ("TCL Google TV RC902V / RC802V / C645 / P735 (RCA_38 38kHz)", tcl_rc902v_38, 115),
        ("TCL Android TV RC802N / RC3100L / P615 (RCA_38 38kHz)", tcl_rc802n_38, 112),
        ("TCL EP640 / S6500 / A325 Smart TV (RCA_38 Power 0xB8)", tcl_ep640_b8_38, 108),
        ("TCL EP640 / S6500 Wake Standby (RCA_38 Power 0x31)", tcl_ep640_wake_38, 106),
        ("TCL / Thomson EU Smart TV (RCA_38 Home 0xEE)", tcl_eu_thomson_38, 104),
        ("TCL Realtek Google TV (NEC 0x80)", realtek_80, 98),
        ("TCL LED / Smart TV MStar (NEC 0x00)", mstar_00, 96),
        ("TCL OEM Panel Skyworth (NECx 0x0E)", skyworth_0e, 94),
        ("TCL Roku TV Alternate 0x57E3 (NEC_EXT)", tcl_roku_57e3, 93),
        ("TCL Roku TV 0x57E3 Power 0x18 (NEC_EXT)", tcl_roku_57e3_alt, 92),
    ]:
        tcl_entry["candidates"].append((lbl, kmap, w))

    tcl_extra_globs = [
        "Flipper-IRDB-main/TVs/TCL/*.ir",
        "Flipper-IRDB-main/_Converted_/IR_Plus/T/TCL/*.ir",
        "Flipper-IRDB-main/TVs/Ffalcon/*.ir",
        "Flipper-IRDB-main/TVs/Thomson/*.ir",
        "Flipper-IRDB-main/_Converted_/IR_Plus/T/THOMSON/*.ir",
        "Flipper-IRDB-main/_Converted_/CSV/T/Thomson/*/*.ir",
        "flipper-official-irdb/database/categories/TVs/Thomson/*/*.ir",
    ]
    for g in tcl_extra_globs:
        for ir_path in sorted(src_dir.glob(g)):
            if NON_TV_MODEL_REGEX.search(ir_path.stem):
                continue
            keys = parse_flipper_ir_keys(ir_path)
            if "POWER" in keys and len(keys) >= 5:
                model = ir_path.stem.replace("_", " ").strip()
                proto_label = dominant_protocol(keys)
                tcl_entry["candidates"].append((f"TCL / {model} ({proto_label})", keys, 74))
                # Với bản chụp RCA 56kHz của TCL/FFALCON/Thomson, tạo thêm bản song sinh RCA_38 38kHz thực tế
                if proto_label == "RCA":
                    rca38_clone = {
                        k: (dict(v, protocol="RCA_38") if v.get("protocol") == "RCA" else v)
                        for k, v in keys.items()
                    }
                    tcl_entry["candidates"].append((f"TCL {model} (RCA_38 38kHz)", rca38_clone, 79))


def compile_database(src_dir: Path) -> Tuple[int, int]:
    brands: Dict[str, dict] = {}
    ingest_legacy_json(brands)
    ingest_vietnam_regional_tv_brands(brands)
    ingest_irplus_tv(src_dir, brands)
    ingest_flipper_irdb(src_dir / "flipper-official-irdb" / "database" / "categories" / "TVs", brands, weight=80)
    ingest_probonopd_irdb(src_dir, brands)
    ingest_flipper_irdb(src_dir / "Flipper-IRDB-main" / "TVs", brands, weight=65)
    ingest_flipper_irdb(src_dir / "UberFlipper" / "TVs", brands, weight=60)
    ingest_lirc_xml(src_dir, brands)
    ingest_streaming_platform_ir(src_dir, brands)
    ingest_tcl_and_xiaomi_deep(src_dir, brands)

    # Kế thừa các họ mã OEM thực tế từ tập đoàn mẹ cho các thương hiệu con phổ biến tại VN (trọng số thấp hơn mã gốc)
    oem_links = [
        ("coocaa", "Coocaa", ["skyworth"]),
        ("aqua", "Aqua", ["haier", "sanyo"]),
        ("iffalcon", "iFFALCON", ["tcl"]),
        ("tcl", "TCL", ["thomson", "ffalcon"]),
        ("casper", "Casper", ["changhong", "hisense"]),
        ("lg", "LG", ["goldstar"]),
    ]
    for child_slug, child_display, parent_slugs in oem_links:
        child_entry = brands.setdefault(
            child_slug, {"brandId": child_slug, "brandName": child_display, "candidates": []}
        )
        for p_slug in parent_slugs:
            for p_label, p_keys, _pw in brands.get(p_slug, {}).get("candidates", []):
                if dominant_protocol(p_keys) != "RAW":
                    child_entry["candidates"].append((f"{child_display} OEM • {p_label}", p_keys, 30))

    ASSETS_IR_DIR.mkdir(parents=True, exist_ok=True)
    if BRANDS_OUT_DIR.exists():
        for old in BRANDS_OUT_DIR.glob("*.json"):
            old.unlink()
    BRANDS_OUT_DIR.mkdir(parents=True, exist_ok=True)

    index_entries: List[dict] = []
    total_codesets = 0

    for slug, bdata in brands.items():
        is_major = slug in MAJOR_TV_BRANDS
        max_cap = MAX_MAJOR_CODESETS if is_major else MAX_MINOR_CODESETS
        candidates = bdata["candidates"]
        candidates.sort(key=lambda item: (item[2], len(item[1])), reverse=True)

        seen_sigs = set()
        unique_items: List[Tuple[str, Dict[str, dict], int]] = []
        for label, keys, weight in candidates:
            if not is_sane_keymap(keys):
                continue
            sig = full_keymap_signature(keys) if is_major else codeset_signature(keys)
            if sig in seen_sigs:
                continue
            seen_sigs.add(sig)
            unique_items.append((label, keys, weight))

        if not unique_items:
            continue

        # Sắp xếp 2 tầng:
        # - Tier 1: đại diện giàu phím nhất của từng họ sóng (POWER, VOL_UP) khác nhau để dò mù nhanh trúng nhất
        # - Tier 2: các biến thể đời máy/phím phụ (HOME, SOURCE, MENU, BACK...) cho phép chọn theo tên Model
        seen_pv = set()
        seen_power = set()
        tier1: List[Tuple[str, Dict[str, dict], int]] = []
        tier2: List[Tuple[str, Dict[str, dict], int]] = []
        # Sắp theo (len(keys), weight) giảm dần trước khi chọn đại diện Tier 1
        unique_items.sort(key=lambda item: (len(item[1]), item[2]), reverse=True)
        for item in unique_items:
            keys_map = item[1]
            pv = power_vol_signature(keys_map)
            pwr_tok = key_spec_token(keys_map.get("POWER"))
            if pv not in seen_pv and ("VOL_UP" in keys_map or pwr_tok not in seen_power):
                seen_pv.add(pv)
                seen_power.add(pwr_tok)
                tier1.append(item)
            else:
                tier2.append(item)

        ordered_items = (tier1 + tier2)[:max_cap]
        deduped_sets: List[dict] = []
        for i, (label, keys, _w) in enumerate(ordered_items, start=1):
            deduped_sets.append(
                {
                    "codeSetId": f"{slug}_{i}",
                    "label": label,
                    "protocol": dominant_protocol(keys),
                    "keys": keys,
                }
            )

        brand_name = bdata["brandName"]
        pop_rank = 999
        aliases: List[str] = []
        if slug in POPULAR_VN_BRANDS:
            pop_rank, brand_name, aliases = POPULAR_VN_BRANDS[slug]

        brand_payload = {
            "brandId": slug,
            "brandName": brand_name,
            "codeSets": deduped_sets,
        }
        shard_path = BRANDS_OUT_DIR / f"{slug}.json"
        shard_path.write_text(
            json.dumps(brand_payload, ensure_ascii=False, separators=(",", ":")),
            encoding="utf-8",
        )

        index_entries.append(
            {
                "brandId": slug,
                "brandName": brand_name,
                "aliases": aliases,
                "codeSetCount": len(deduped_sets),
                "popularRank": pop_rank,
            }
        )
        total_codesets += len(deduped_sets)

    index_entries.sort(key=lambda e: (e["popularRank"], e["brandName"].lower()))
    INDEX_OUT_FILE.write_text(
        json.dumps(index_entries, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    return len(index_entries), total_codesets


def verify_assets() -> None:
    assert INDEX_OUT_FILE.exists(), f"Missing {INDEX_OUT_FILE}"
    index_data = json.loads(INDEX_OUT_FILE.read_text(encoding="utf-8"))
    assert len(index_data) >= 200, f"Expected >= 200 TV brands, got {len(index_data)}"

    slug_re = re.compile(r"^[a-z0-9_]+$")
    seen_ids = set()
    total_sets = 0
    proto_counter = collections.Counter()

    for entry in index_data:
        bid = entry["brandId"]
        assert slug_re.match(bid), f"Invalid brandId slug: {bid}"
        assert bid not in seen_ids, f"Duplicate brandId: {bid}"
        seen_ids.add(bid)

        shard_file = BRANDS_OUT_DIR / f"{bid}.json"
        assert shard_file.exists(), f"Missing shard file for {bid}"
        shard = json.loads(shard_file.read_text(encoding="utf-8"))
        assert shard["brandId"] == bid
        code_sets = shard["codeSets"]
        assert len(code_sets) == entry["codeSetCount"] and len(code_sets) > 0
        total_sets += len(code_sets)

        for cs in code_sets:
            assert cs["protocol"] in VALID_PROTOCOLS, f"Invalid protocol {cs['protocol']}"
            proto_counter[cs["protocol"]] += 1
            keys = cs["keys"]
            assert "POWER" in keys, f"{bid}/{cs['codeSetId']} missing POWER"
            for k, spec in keys.items():
                assert k in VALID_TV_KEY_SET, f"Invalid TvKey {k}"
                assert spec["protocol"] in VALID_PROTOCOLS, f"Invalid key protocol {spec['protocol']}"

    assert total_sets >= 1500, f"Expected >= 1500 TV codeSets, got {total_sets}"
    count_by_id = {e["brandId"]: e["codeSetCount"] for e in index_data}
    for req_id, min_cnt in [("samsung", 40), ("sony", 40), ("lg", 30), ("panasonic", 30), ("philips", 40)]:
        actual = count_by_id.get(req_id, 0)
        assert actual >= min_cnt, f"Expected {req_id} >= {min_cnt} codeSets, got {actual}"
    print(f"VERIFY OK: {len(index_data)} TV brands, {total_sets} deduplicated TV codeSets")
    print("Protocol distribution:", dict(proto_counter.most_common()))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--src-dir", type=Path, default=DEFAULT_SCRATCH_SRC)
    parser.add_argument("--verify-only", action="store_true")
    args = parser.parse_args()

    if not args.verify_only:
        b_count, cs_count = compile_database(args.src_dir)
        print(f"COMPILED: {b_count} TV brands, {cs_count} TV codeSets")
    verify_assets()
    return 0


if __name__ == "__main__":
    sys.exit(main())
