# ForgeGradle 2.3 engine for Minecraft 1.12.2

Source imported from LuxinfineTeam/ForgeGradle-2_3 at 8c0cf27, including
the local setup/cache, ASM merger and ForgeFlower isolation fixes.
Engine classes live in `team.luxinfine.forge.mc1_12`; runtime templates retain
their Minecraft-facing class names. Both engines use the normal Gradle
plugin classpath. Private packages preserve incompatible MCP/formatter
versions and the byte-exact legacy ASM merger. Srg2Source uses its standard
per-source extraction instead of overriding the shared Eclipse JDT classes.

Original ForgeGradle and anatawa12 copyright/licence notices are retained
in the source files and LICENSE.
