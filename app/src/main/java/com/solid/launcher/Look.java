package com.solid.launcher;

import android.graphics.Color;

/** Color de acento y nombre corto de cada sistema. */
final class Look {
    private Look() {}

    static String name(String id, String full) {
        return switch (id) {
            case "psx" -> "PlayStation";
            case "ps2" -> "PlayStation 2";
            case "ps3" -> "PlayStation 3";
            case "ps4" -> "PlayStation 4";
            case "psp" -> "PSP";
            case "psvita" -> "PS Vita";
            case "gb" -> "Game Boy";
            case "gbc" -> "Game Boy Color";
            case "gba" -> "Game Boy Advance";
            case "gc" -> "GameCube";
            case "wii" -> "Wii";
            case "wiiu" -> "Wii U";
            case "nes" -> "NES";
            case "snes", "snesna" -> "Super Nintendo";
            case "sfc" -> "Super Famicom";
            case "famicom" -> "Famicom";
            case "dreamcast" -> "Dreamcast";
            case "saturn", "saturnjp" -> "Saturn";
            case "megadrive", "megadrivejp" -> "Mega Drive";
            case "genesis" -> "Genesis";
            case "gamegear" -> "Game Gear";
            case "mastersystem" -> "Master System";
            case "mame" -> "MAME";
            case "neogeo" -> "Neo Geo";
            case "xbox" -> "Xbox";
            case "xbox360" -> "Xbox 360";
            case "windows" -> "Windows";
            case "steam" -> "Steam";
            case "pcengine" -> "PC Engine";
            case "wonderswan" -> "WonderSwan";
            case "virtualboy" -> "Virtual Boy";
            default -> full;
        };
    }

    static int color(String id) {
        if (id == null) return 0xFF8A8F9C;
        switch (id) {
            case "nds": return 0xFF5AA9FF;
            case "n3ds": return 0xFFFF4D5E;
            case "switch": return 0xFFFF2D3F;
            case "gb": return 0xFF9BBC3F;
            case "gbc": return 0xFFB45CFF;
            case "gba": return 0xFF7A6BFF;
            case "gc": return 0xFF8C6BE8;
            case "wii": return 0xFF3EC6F0;
            case "wiiu": return 0xFF1FA2D8;
            case "n64": return 0xFF35B558;
            case "nes": case "famicom": case "fds": return 0xFFE5484D;
            case "snes": case "sfc": case "snesna": return 0xFF9A7BE0;
            case "psx": return 0xFFC5CAD6;
            case "ps2": return 0xFF3D6BFF;
            case "ps3": return 0xFFAEB8C8;
            case "ps4": return 0xFF2F7BFF;
            case "psp": return 0xFF56D0C9;
            case "psvita": return 0xFF2E9BFF;
            case "dreamcast": return 0xFFFF8A3D;
            case "saturn": case "saturnjp": return 0xFF6F8BFF;
            case "megadrive": case "genesis": case "megadrivejp": return 0xFFFF5470;
            case "mastersystem": case "gamegear": return 0xFF3E8BFF;
            case "arcade": case "mame": case "fbneo": return 0xFFFFC53D;
            case "neogeo": return 0xFFFFB020;
            case "xbox": case "xbox360": return 0xFF6CCB3F;
            case "add": return 0xFF6E7BFF;
            case "steam": case "windows": case "epic": case "pcgames": return 0xFF58B4F0;
            case "android": case "androidgames": return 0xFF3DDC84;
            case "fav": return 0xFFFFD257;
            case "apps": return 0xFF5C5F6B;
        }
        return Color.HSVToColor(new float[]{Math.abs(id.hashCode() * 47) % 360, .55f, .95f});
    }
}
