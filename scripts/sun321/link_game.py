"""Link the packaged Hybrid 3.21 copy to its x86 modifier. The source game stays untouched."""
from pathlib import Path
import sys

import lief


source = Path(sys.argv[1]) / "PlantsVsZombies.exe"
target = Path(__file__).resolve().parents[2] / "artifacts/sun321-dll/game/PlantsVsZombies.exe"
game = lief.PE.parse(source.read_bytes())
game.add_import("Sun321.dll").add_entry("Hybrid321")
config = lief.PE.Builder.config_t()
config.imports = True
config.resources = False
config.relocations = False  # This fixed-base EXE has no relocation directory.
target.write_bytes(game.write_to_bytes(config))
