// In-process component linked only into the Hybrid 3.21 package copy.
#define WIN32_LEAN_AND_MEAN
#include <winsock2.h>
#include <windows.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>

static_assert(sizeof(void*) == 4, "Build Sun321 for Win32");

enum Status : DWORD { Ok, NoBoard, ReadError, WriteError, ChangedCode, RestoreError, NoPlayer, BadRequest, NotEndless, Pending };

// The panel sends two network-order words (operation, argument).
enum Operation : DWORD {
    Free = 1, Cooldown, Anywhere, Column, Invincible, Collect, Awake, PauseSpawn,
    RandomBullet, FastAttack, EndlessCar, NoFog, Conveyor, AllPlants,
    Heroes, Vases, NoHoles, SuperShovel, OneHit, AdvancedPause,
    Sun, Gold, Silver, Diamond, KillZombies, ClearPlants, Win, AllLevels, Speed,
    EndlessRound, RestoreCars, StartCars
};

struct Reply {
    DWORD status;
    DWORD value;
};

static bool readWord(HANDLE game, DWORD address, DWORD& value) {
    return ReadProcessMemory(game, reinterpret_cast<const void*>(address), &value, sizeof(value), nullptr);
}

static Reply resource(HANDLE game, DWORD address, DWORD request) {
    DWORD value;
    if (request != MAXDWORD &&
        !WriteProcessMemory(game, reinterpret_cast<void*>(address), &request, sizeof(request), nullptr))
        return {WriteError, GetLastError()};
    if (!readWord(game, address, value)) return {ReadError, GetLastError()};
    return {Ok, value};
}

static Reply killZombies(HANDLE game, DWORD board) {
    DWORD base, count, cleared = 0;
    if (!readWord(game, board + 0x90, base) || !readWord(game, board + 0x94, count))
        return {ReadError, GetLastError()};
    for (DWORD i = 0; i < count; ++i) {
        const DWORD zombie = base + i * 0x304;
        DWORD id, dead;
        if (!readWord(game, zombie + 0x158, id) || !readWord(game, zombie + 0xEC, dead))
            return {ReadError, GetLastError()};
        if (!(id >> 16) || (dead & 0xff)) continue;
        const DWORD state = 3;
        if (!WriteProcessMemory(game, reinterpret_cast<void*>(zombie + 0x28), &state, sizeof(state), nullptr))
            return {WriteError, GetLastError()};
        ++cleared;
    }
    return {Ok, cleared};
}

// Hybrid 3.21 only (pinned by build.ps1). Restore the game's own bytes,
// including the original JE at 0x410958 rather than the desktop editor's JAE.
constexpr char terrainCheck[] = "\x83\xf9\x02\x8b\x4c\x24\x2c\x0f\x84\xc0\xe8\xb8\xff";
constexpr char pickupDelay[] = "\x0f\x84\x20\x00\x00\x00\x81\x7b\x4c\xbc\x02\x00\x00\x0f\x8e\x13\x00\x00\x00";
struct Change {
    DWORD address;
    const char* normal;
    char active[sizeof(pickupDelay) - 1]{};
    size_t size;

    template<size_t N>
    constexpr Change(DWORD a, const char (&off)[N], const char (&on)[N])
        : address(a), normal(off), size(N - 1) {
        static_assert(N <= sizeof(pickupDelay), "Enlarge readback buffer for longer changes");
        for (size_t i = 0; i < size; ++i) active[i] = on[i];
    }
    template<size_t N>
    Change(DWORD a, const char (&off)[N], void (*rule)())
        : address(a), normal(off), size(N - 1) {
        static_assert(N >= 6 && N <= sizeof(pickupDelay));
        active[0] = '\xe8';
        const DWORD offset = reinterpret_cast<DWORD>(rule) - (a + 5);
        std::memcpy(active + 1, &offset, sizeof(offset));
        std::memset(active + 5, 0x90, size - 5);
    }
};

static constexpr Change freePlant[] = {
    {0x41BA70, "\x3b\xd8\x7f\x0c\x2b\xf3", "\x90\x90\x90\x90\x90\x90"},
    {0x48881B, "\x84\xc0\x0f\x85\x94\x01\x00\x00", "\xe9\x97\x01\x00\x00\x0f\x1f\x00"},
    {0x48847F, "\x75", "\xeb"},
    {0x40F8A2, "\x75", "\xeb"},
    {0x488565, "\x84\xc0\x75\x0c", "\xeb\x0e\x90\x90"},
};
static constexpr Change noCooldown[] = {
    {0x487296, "\x7e", "\x70"},
    {0x488250, "\x75", "\xeb"},
    {0x488E76, "\x00", "\x01"},
};
static constexpr Change anywhere[] = {
    {0x425634, "\x83\xf8\xff\x74\x18", "\xeb\x1b\x0f\x1f\x00"},
    {0x40E3C6, "\x85\xdb\x0f\x84\x91\x00\x00\x00", "\xe9\x94\x00\x00\x00\x0f\x1f\x00"},
    {0x40FE2D, "\x85\xc0\x0f\x84\x1f\x09\x00\x00", "\xe9\x22\x09\x00\x00\x0f\x1f\x00"},
    {0x42A2D6, "\x85\xc0\x0f\x84\xdf\x00\x00\x00", "\xe9\xe2\x00\x00\x00\x0f\x1f\x00"},
    {0x438E3E, "\x85\xc0\x74\x32", "\xeb\x34\x66\x90"},
    {0x40E263, "\x83\xf9\x03\x8b\x5c\x24\x24\x75\x27", "\x8b\x5c\x24\x24\xeb\x2a\x0f\x1f\x00"},
    {0x87FA00, terrainCheck,
               "\x0f\x1f\x00\x8b\x4c\x24\x2c\x66\x0f\x1f\x44\x00\x00"},
    {0x410908, "\x83\xfb\x17\x75\x0f", "\xeb\x12\x90\x90\x90"},
    {0x410958, "\x85\xc0\x74\x78", "\xeb\x7a\x90\x90"},
    {0x410960, "\x75", "\xeb"},
    {0x410B11, "\x74\x05", "\x90\x90"},
    {0x410B16, "\x75", "\xeb"},
    {0x410BA2, "\x75", "\xeb"},
    {0x410967, "\x75", "\xeb"},
};

static constexpr Change invincible[] = {
    // 3.21 routes bites and projectiles through the same damage routine.
    {0xB130D1, "\x0f\x84", "\x90\xe9"}, // take its existing no-damage exit
    {0xA33013, "\x04", "\x00"},         // direct bite damage to a shield
    {0x41CC2F, "\x74", "\xeb"},         // explosion
    {0x5276EA, "\x75", "\xeb"},         // fire
    {0x52E93B, "\x74", "\xeb"},         // crushing
    {0x8E0603, "\x0f\x84", "\x90\xe9"}, // bungee target exclusion
};
static constexpr Change autoCollect[] = {
    // Preserve the mode exclusion and the 700-tick delay for special drops.
    // Only currency and sun (types 1..6) go straight to the original pickup check.
    {0xAFB0AE, pickupDelay,
               "\x74\x24\x83\x7b\x58\x06\x76\x0b\x81\x7b\x4c\xbc\x02\x00\x00\x7e\x15\x66\x90"},
};
static constexpr Change columnMode[] = {
    {0x410ADF, "\xe9\x1c\xbf\x42\x00", "\xeb\x0b\x90\x90\x90"},
    {0x439035, "\xe9\xc6\x3b\x40\x00", "\xeb\x0b\x90\x90\x90"},
};
static constexpr Change noSleep[] = {
    // SetSleeping reads its boolean argument into BL. Keep the wake path intact.
    {0x45E864, "\x8a\x5c\x24\x14", "\xb3\x00\x90\x90"},
};
static constexpr Change pauseSpawn[] = {{0x4265DC, "\x74\xce", "\xeb\xce"}};
static constexpr Change noFog[] = {
    // Both normal fog and the 3.21-specific scene enter here to queue the fog layer.
    {0x416EC4, "\x8d\x0c\x7f", "\xeb\x18\x90"},
};
static constexpr Change conveyor[] = {
    {0x422D1F, "\x0f\x8f\x63\x07\x00\x00", "\x90\x90\x90\x90\x90\x90"},
    {0x489CA1, "\x85\xc0", "\x33\xc0"},
};
static constexpr Change allPlants[] = {
    {0x453B20, "\xe9\xdb\xc4\x4d\x00", "\xb0\x01\xc3\x90\x90"},
};
static constexpr Change heroes[] = {
    {0x9F10A4, "\x56\x50\x51\x52\x6a\x00", "\xc6\x47\x48\x01\xeb\x31"},
};
static constexpr Change vases[] = {
    {0x44E5CC, "\x85\xc0\x7e\x06\x83\xc0\xff\x89\x47\x4c", "\xc7\x47\x4c\x64\x00\x00\x00\x90\x90\x90"},
};
static constexpr Change noHoles[] = {
    // Omit the crater's plant removal pass, then retire type-2 grid items
    // for all three crater variants before they obstruct planting.
    {0x466668, "\x84\xc0\x74\x2e", "\xeb\x30\x66\x90"},
    {0x41D790, "\x83\x7e\x18\x00\x7e\x08\x83\x46\x18\xff", "\xc6\x46\x20\x01\xeb\x16\x90\x90\x90\x90"},
};

// The 3.21 shovel already handles special plants before reaching this site.
// Ask the game for the current seed price and credit it once, before Plant::Die.
static __declspec(naked) void refundPlant() {
    __asm {
        pushad
        mov eax, [ebp+24h]
        mov edi, [ebp+4]
        mov edx, -1
        mov ecx, 0041DAE0h
        call ecx
        test eax, eax
        jle finish
        add [edi+5560h], eax
        jno finish
        mov dword ptr [edi+5560h], 7FFFFFFFh
    finish:
        popad
        add [edi+579Ch], ebx
        ret
    }
}
static const Change superShovel[] = {{0x4111D8, "\x01\x9f\x9c\x57\x00\x00", refundPlant}};

// At the normal damage dispatch, the game has already checked invulnerability
// and death states. Only augment positive hits on hostile zombies.
static __declspec(naked) void lethalHit() {
    __asm {
        test ebp, ebp
        jle normal
        cmp byte ptr [esi+0B8h], 0
        jne normal
        mov eax, [esi+0C8h]
        cmp dword ptr [esi+0C4h], 0
        je shield
        add eax, [esi+0D0h]
    shield:
        cmp dword ptr [esi+0D8h], 0
        je balloon
        add eax, [esi+0DCh]
    balloon:
        cmp ecx, 49h
        je airborne
        cmp ecx, 4Ah
        jne apply
    airborne:
        add eax, [esi+0E4h]
    apply:
        cmp eax, ebp
        cmovg ebp, eax
    normal:
        cmp ecx, 49h
        mov eax, ebp
        ret
    }
}
static const Change oneHit[] = {
    {0x5317FA, "\x83\xf9\x49\x8b\xc5", lethalHit},
    // Diamond and gift-box helmets otherwise cap this hit at 20 or 50.
    {0x907C05, "\x83\xbd\xc4\x00\x00\x00\x0f", "\xeb\x34\x90\x90\x90\x90\x90"},
};

// Keep the desktop editor's input updates while skipping combat simulation.
// Leave the native menu and pre-battle card selection on their normal paths.
static __declspec(naked) void pausedBoard() {
    __asm {
        cmp byte ptr [ebp+164h], 0
        jne nativePath
        push eax
        mov eax, [ebp+8Ch]
        cmp dword ptr [eax+7FCh], 3
        pop eax
        jne nativePath
        add esp, 4 // discard our call's return address
        pushad
        mov esi, [ebp+148h]
        mov eax, 00448330h
        call eax
        mov edi, [ebp+13Ch]
        mov eax, 00438DA0h
        call eax
        mov esi, [ebp+138h]
        mov eax, 00438780h
        call eax
        popad
        mov edx, [ebp+13Ch]
        mov eax, [ebp+138h]
        mov ecx, 00415E18h // the original board update epilogue
        jmp ecx
    nativePath:
        cmp byte ptr [ebp+164h], 0
        ret
    }
}
static const Change advancedPause[] = {
    {0x415DF0, "\x80\xbd\x64\x01\x00\x00\x00", pausedBoard},
};

static __declspec(naked) void wrapMower() {
    // Test on each movement update, not on a rendered frame. Fast-forward can
    // skip the desktop editor's entire 785..800 drawing interval.
    __asm {
        cmp dword ptr [ebp+8], 44444000h // signed so a negative X stays on the left
        jl done
        mov dword ptr [ebp+8], 0C2C80000h
    done:
        fld dword ptr [ebp+8]
        fcomp qword ptr ds:[00796100h]
        ret
    }
}
static const Change endlessCar[] = {
    {0x458A34, "\xd9\x45\x08\xdc\x1d\x00\x61\x79\x00", wrapMower},
    {0x45895A, "\x0f\x85", "\x90\xe9"}, // Keep unupgraded mowers afloat on pool lanes.
};

static __declspec(naked) void chooseBullet() {
    // The desktop editor's default selection excludes Doom, Mine and Pepper.
    __asm {
        push ecx
        push edx
    draw:
        mov eax, 143
        mov edx, 005AF400h
        call edx
        cmp eax, 11
        je draw
        cmp eax, 22
        je draw
        cmp eax, 24
        je draw
        pop edx
        pop ecx
        mov [ebp+5Ch], eax
        mov eax, esi
        ret
    }
}
static const Change randomBullet[] = {
    {0x9815F6, "\xe8\xb5\xd6\xae\xff", "\x90\x90\x90\x90\x90"},
    {0x46C769, "\x89\x45\x5c\x8b\xc6", chooseBullet},
};

// The normal update already ran once. Add three updates, then preserve the
// original plant-specific attack bonuses checked immediately after this call.
static __declspec(naked) void extraAttacks() {
    __asm {
        push esi
        mov esi, 3
    repeatUpdate:
        pushad
        mov eax, edi
        call dword ptr [esp+24h] // update function below saved ESI and PUSHAD
        popad
        dec esi
        jnz repeatUpdate
        pop esi
        add esp, 4
        cmp dword ptr [edi+204h], 0
        ret
    }
}
static __declspec(naked) void extraShots() {
    __asm push 00464820h
    __asm jmp extraAttacks
}
static __declspec(naked) void extraPlantTicks() {
    __asm push 0045F8A0h
    __asm jmp extraAttacks
}
static const Change fastAttack[] = {
    {0x9D080F, "\x83\xbf\x04\x02\x00\x00\x00", extraShots},
    {0x9D040F, "\x83\xbf\x04\x02\x00\x00\x00", extraPlantTicks},
};

static DWORD writeChange(const Change& change, bool enable, DWORD& originalProtection) {
    void* dest = reinterpret_cast<void*>(change.address);
    const char* data = enable ? change.active : change.normal;
    DWORD previous, unused;
    if (!VirtualProtect(dest, change.size, PAGE_EXECUTE_READWRITE, &previous)) return GetLastError();
    // Keep the initial protection for rollback if the restore itself fails.
    if (!originalProtection) originalProtection = previous;
    // A local store goes through the game's own Box64 translation context.
    std::memcpy(dest, data, change.size);
    if (!VirtualProtect(dest, change.size, originalProtection, &unused)) return GetLastError();
    if (!FlushInstructionCache(GetCurrentProcess(), dest, change.size)) return GetLastError();
    return ERROR_SUCCESS;
}

template<size_t N>
static Reply setRule(HANDLE game, const Change (&changes)[N], bool enable) {
    // A switch has multiple sites. Don't leave a partially changed rule on failure.
    char bytes[sizeof(pickupDelay) - 1];
    DWORD protections[N]{};
    size_t applied = 0;
    Reply result{Ok, enable};
    for (const Change& change : changes) {
        auto address = reinterpret_cast<const void*>(change.address);
        if (!ReadProcessMemory(game, address, bytes, change.size, nullptr)) {
            result = {ReadError, GetLastError()};
            break;
        }
        if (std::memcmp(bytes, enable ? change.normal : change.active, change.size)) {
            result = {ChangedCode, change.address};
            break;
        }
        DWORD error = writeChange(change, enable, protections[applied]);
        if (protections[applied]) ++applied;
        if (error) {
            result = {WriteError, error};
            break;
        }
        if (!ReadProcessMemory(game, address, bytes, change.size, nullptr)) {
            result = {ReadError, GetLastError()};
            break;
        }
        if (std::memcmp(bytes, enable ? change.active : change.normal, change.size)) {
            result = {ChangedCode, change.address};
            break;
        }
    }
    if (result.status != Ok) {
        while (applied) {
            --applied;
            DWORD error = writeChange(changes[applied], !enable, protections[applied]);
            if (error) result = {RestoreError, error};
        }
    }
    return result;
}

static Reply unlockLevels(HANDLE game, DWORD player) {
    // 3.21 stores completion at player + 0x2C + mode * 4. The desktop
    // adventure, challenge and shop ranges overlap. Visit their union once.
    struct Range { DWORD first, end; };
    constexpr Range ranges[] = {
        {0x100, 0x449}, {0x800, 0x880}, {0x900, 0x980}, {0xA00, 0xA80},
        {0xB00, 0xB80}, {0xC00, 0xC80}, {0xD20, 0xDA0},
    };
    DWORD scores[0x449 - 0x100];
    DWORD changed = 0;
    for (auto range : ranges) {
        const DWORD count = range.end - range.first;
        DWORD* destination = reinterpret_cast<DWORD*>(player + 0x2C + range.first * 4);
        if (!ReadProcessMemory(game, destination, scores, count * sizeof(DWORD), nullptr))
            return {ReadError, GetLastError()};
        // Survival records can exceed one. Only fill runs of incomplete slots.
        for (DWORD i = 0; i < count;) {
            if (scores[i]) { ++i; continue; }
            const DWORD begin = i;
            while (i < count && !scores[i]) scores[i++] = 1;
            if (!WriteProcessMemory(game, destination + begin, scores + begin,
                                    (i - begin) * sizeof(DWORD), nullptr))
                return {WriteError, GetLastError()};
            changed += i - begin;
        }
    }
    return {Ok, changed};
}

// Game-owned object pools must be updated on the board thread. This update
// runs even during advanced pause, before simulation stops.
static volatile LONG pendingAction;
static DWORD requestedBoard;

static void removePlants(DWORD board) {
    const DWORD count = *reinterpret_cast<DWORD*>(board + 0xB0);
    auto die = reinterpret_cast<void (__stdcall*)(DWORD)>(0x4679B0);
    for (DWORD i = 0; i < count; ++i) {
        const DWORD plant = *reinterpret_cast<DWORD*>(board + 0xAC) + i * 0x304;
        if ((*reinterpret_cast<DWORD*>(plant + 0x148) >> 16) && !*reinterpret_cast<BYTE*>(plant + 0x141))
            die(plant);
    }
}

static void updateCars(DWORD board, bool restore) {
    DWORD pool = board + 0x100;
    const DWORD base = *reinterpret_cast<DWORD*>(pool);
    const DWORD count = *reinterpret_cast<DWORD*>(pool + 4);
    bool occupied[6]{}; // Board::InitLawnMowers checks six row descriptors.
    for (DWORD i = 0; i < count; ++i) {
        DWORD car = base + i * 0x48;
        if (!(*reinterpret_cast<DWORD*>(car + 0x44) >> 16) || *reinterpret_cast<BYTE*>(car + 0x30)) continue;
        DWORD row = *reinterpret_cast<DWORD*>(car + 0x14);
        if (row >= 6) continue;
        occupied[row] = true;
        if (!restore) {
            __asm {
                mov esi, car
                mov eax, 00458DA0h
                call eax
            }
        }
    }
    if (!restore) return;
    for (DWORD row = 0; row < 6; ++row) {
        if (occupied[row] || !*reinterpret_cast<DWORD*>(board + 0x5D8 + 4 * row)) continue;
        // Use the allocator and constructor called by 40BCFF. Set the new
        // mower's coordinates locally, without patching other mower instances.
        DWORD car;
        __asm {
            mov esi, pool
            mov eax, 0041E120h
            call eax
            mov car, eax
            push eax
            mov eax, row
            mov ecx, 00458000h
            call ecx
        }
        *reinterpret_cast<float*>(car + 8) = -21.0f;
        *reinterpret_cast<BYTE*>(car + 0x31) = 1;
    }
}

static void __stdcall runBoardAction(DWORD board) {
    const DWORD app = *reinterpret_cast<DWORD*>(board + 0x8C);
    if (requestedBoard == board && *reinterpret_cast<DWORD*>(app + 0x7FC) == 3) {
        if (pendingAction == ClearPlants) removePlants(board);
        else updateCars(board, pendingAction == RestoreCars);
    }
    InterlockedExchange(&pendingAction, 0);
}

static __declspec(naked) void beforeBoardUpdate() {
    __asm {
        cmp pendingAction, 0
        je original
        pushad
        push eax
        call runBoardAction
        popad
    original:
        mov edx, 0040EAB0h
        jmp edx
    }
}

static Reply requestBoardAction(HANDLE game, DWORD board, DWORD op) {
    static const Change update[] = {{0x415D94, "\xe8\x17\x8d\xff\xff", beforeBoardUpdate}};
    static bool installed = false;
    if (!installed) {
        Reply result = setRule(game, update, true);
        if (result.status != Ok) return result;
        installed = true;
    }
    if (pendingAction) return {Pending, 0};
    requestedBoard = board;
    InterlockedExchange(&pendingAction, static_cast<LONG>(op));
    return {Ok, 0};
}

static Reply command(HANDLE game, DWORD op, DWORD value) {
    const bool enable = value != 0;
    switch (op) {
        case Free:         return setRule(game, freePlant, enable);
        case Cooldown:     return setRule(game, noCooldown, enable);
        case Anywhere:     return setRule(game, anywhere, enable);
        case Column:       return setRule(game, columnMode, enable);
        case Invincible:   return setRule(game, invincible, enable);
        case Collect:      return setRule(game, autoCollect, enable);
        case Awake:        return setRule(game, noSleep, enable);
        case PauseSpawn:   return setRule(game, pauseSpawn, enable);
        case RandomBullet: return setRule(game, randomBullet, enable);
        case FastAttack:   return setRule(game, fastAttack, enable);
        case EndlessCar:   return setRule(game, endlessCar, enable);
        case NoFog:        return setRule(game, noFog, enable);
        case Conveyor:     return setRule(game, conveyor, enable);
        case AllPlants:    return setRule(game, allPlants, enable);
        case Heroes:       return setRule(game, heroes, enable);
        case Vases:        return setRule(game, vases, enable);
        case NoHoles:      return setRule(game, noHoles, enable);
        case SuperShovel:  return setRule(game, superShovel, enable);
        case OneHit:       return setRule(game, oneHit, enable);
        case AdvancedPause: return setRule(game, advancedPause, enable);
    }
    DWORD app, player, board;
    if (!readWord(game, 0x6A9EC0, app)) return {ReadError, GetLastError()};
    if (!app) return {NoPlayer, 0};
    if (op == Speed) {
        // Frame duration in ms. Clear the game's separate slow/fast overrides.
        if (value != MAXDWORD) {
            if (value != 20 && value != 10 && value != 5 && value != 2 && value != 1)
                return {BadRequest, op};
            const WORD flags = 0;
            if (!WriteProcessMemory(game, reinterpret_cast<void*>(0x6A9EAA), &flags, sizeof(flags), nullptr))
                return {WriteError, GetLastError()};
        }
        return resource(game, app + 0x454, value);
    }
    if ((op >= Gold && op <= Diamond) || op == AllLevels) {
        if (!readWord(game, app + 0x82C, player)) return {ReadError, GetLastError()};
        if (!player) return {NoPlayer, 0};
        if (op == AllLevels) return unlockLevels(game, player);
        return resource(game, player + (op == Gold ? 0x20C : op == Silver ? 0x208 : 0x210), value);
    }
    if (!readWord(game, app + 0x768, board)) return {ReadError, GetLastError()};
    if (!board) return {NoBoard, 0};
    if (op == Sun) return resource(game, board + 0x5560, value);
    BYTE survival = 0;
    if (op == EndlessRound || op == Win) {
        // Use the game's own survival-mode predicate (3.21 has extra modes).
        __asm {
            mov eax, app
            mov ecx, 004536D0h
            call ecx
            mov survival, al
        }
    }
    if (op == EndlessRound) {
        if (!survival) return {NotEndless, 0};
        DWORD challenge;
        if (!readWord(game, board + 0x160, challenge)) return {ReadError, GetLastError()};
        if (!challenge) return {NoBoard, 0};
        return resource(game, challenge + 0x6C, value);
    }
    DWORD scene;
    if (!readWord(game, app + 0x7FC, scene)) return {ReadError, GetLastError()};
    if (scene != 3) return {NoBoard, 0};
    if (op == KillZombies) return killZombies(game, board);
    if (op == ClearPlants || op == StartCars || op == RestoreCars) return requestBoardAction(game, board, op);
    if (op == Win) {
        if (survival) {
            // At countdown 1 the game prepares the next wave (408C30).
            // Setting the completion flag directly skips this on endless boards.
            const DWORD countdown = 2;
            if (!WriteProcessMemory(game, reinterpret_cast<void*>(board + 0x5604), &countdown, sizeof(countdown), nullptr))
                return {WriteError, GetLastError()};
            return {Ok, 1};
        }
        const BYTE complete = 1;
        if (!WriteProcessMemory(game, reinterpret_cast<void*>(board + 0x55FC), &complete, 1, nullptr))
            return {WriteError, GetLastError()};
        return {Ok, complete};
    }
    return {BadRequest, op};
}

static bool sendAll(SOCKET socket, const void* message, int length) {
    auto bytes = static_cast<const char*>(message);
    while (length) {
        int n = send(socket, bytes, length, 0);
        if (n <= 0) return false;
        bytes += n;
        length -= n;
    }
    return true;
}

static void serve(SOCKET socket, HANDLE game, bool& paused) {
    for (;;) {
        DWORD request[2];
        int used = 0;
        while (used < int(sizeof(request))) {
            int n = recv(socket, reinterpret_cast<char*>(&request) + used, sizeof(request) - used, 0);
            if (n <= 0) return;
            used += n;
        }
        DWORD op = ntohl(request[0]);
        Reply reply = command(game, op, ntohl(request[1]));
        if (op == AdvancedPause && reply.status == Ok) paused = reply.value != 0;
        reply.status = htonl(reply.status);
        reply.value = htonl(reply.value);
        if (!sendAll(socket, &reply, sizeof(reply))) return;
    }
}

static DWORD report(const char* stage, DWORD error) {
    std::fprintf(stderr, "Sun321: %s failed (%lu)\n", stage, error);
    return error;
}

static DWORD WINAPI connectPanel(void*) {
    char port[6], token[37];
    DWORD length = GetEnvironmentVariableA("PVZ_SUN_PORT", port, sizeof(port));
    if (!length || length >= sizeof(port) ||
        GetEnvironmentVariableA("PVZ_SUN_TOKEN", token, sizeof(token)) != 36)
        return report("panel environment", ERROR_INVALID_DATA);
    WSADATA wsa;
    int error = WSAStartup(MAKEWORD(2, 2), &wsa);
    if (error) return report("WSAStartup", error);
    SOCKET panel = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (panel == INVALID_SOCKET) {
        error = WSAGetLastError();
        WSACleanup();
        return report("socket", error);
    }
    sockaddr_in address{};
    address.sin_family = AF_INET;
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    address.sin_port = htons(static_cast<u_short>(std::atoi(port)));
    if (connect(panel, reinterpret_cast<sockaddr*>(&address), sizeof(address)) != 0)
        report("connect", WSAGetLastError());
    else if (!sendAll(panel, token, 36))
        report("handshake", WSAGetLastError());
    else {
        bool paused = false;
        serve(panel, GetCurrentProcess(), paused);
        if (paused) {
            // There is no resume button once this panel has disconnected.
            Reply resume = setRule(GetCurrentProcess(), advancedPause, false);
            if (resume.status != Ok) report("resume after disconnect", resume.value);
        }
    }
    closesocket(panel);
    WSACleanup();
    return 0;
}

extern "C" __declspec(dllexport) const DWORD Hybrid321 = 321;

BOOL WINAPI DllMain(HINSTANCE, DWORD reason, LPVOID) {
    if (reason == DLL_PROCESS_ATTACH) {
        // Never wait for the worker or perform socket I/O under the loader lock.
        HANDLE worker = CreateThread(nullptr, 0, connectPanel, nullptr, 0, nullptr);
        if (worker) CloseHandle(worker);
        else OutputDebugStringA("Sun321: panel thread could not start");
    }
    return TRUE;
}
