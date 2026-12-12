# AliveOrDead

A chat-only reaction minigame for Minecraft 26.3 servers running Paper or Purpur.

## Gameplay

- A new round starts after a random delay of 20–120 seconds.
- Every round begins with a `GET READY` warning and a 3-second countdown in chat.
- The warning is a safe preparation phase. Jumping, sneaking, or leaving during this phase does not cause damage or create a penalty.
- After `[GO]`, players must follow one instruction:
  - `ALIVE` — jump with `SPACE` and do not sneak.
  - `DEAD` — sneak with `SHIFT` and do not jump.
- Players have 2 seconds to react after `[GO]`.
- A wrong action, using both actions in one round, or timing out causes 10 damage.
- Leaving after `[GO]` but before responding saves a penalty for the player's next login.
- The same instruction is not selected in consecutive rounds.

All instructions are sent as normal chat messages. The plugin does not use titles, action bars, or boss bars.

## Requirements

- Minecraft 26.3
- Paper or Purpur 26.3
- Java 25
- Gradle 9.8.2 to build locally

## Build

Run this command from the project root:

```bash
gradle clean build
```

The plugin JAR is created at:

```text
build/libs/AliveOrDead-0.0.1.jar
```

GitHub Actions also builds the project on every push and pull request. The generated JAR is uploaded as a workflow artifact.

## Install

1. Build the project or download the JAR from the GitHub Actions artifact.
2. Put `AliveOrDead-0.0.1.jar` in the server's `plugins` folder.
3. Restart the server.

## Commands

- `/aliveordie start` — start the automatic round cycle.
- `/aliveordie stop` — stop the game.
- `/aliveordie status` — check the current game status.

The commands require the `aliveordie.admin` permission, which is granted to server operators by default.

## Configuration

Edit `plugins/AliveOrDead/config.yml`:

```yaml
config-version: 4
auto-start: true
round-interval-min-seconds: 20
round-interval-max-seconds: 120
warning-time-seconds: 3
reaction-time-seconds: 2
wrong-move-damage: 10.0
```

Older configuration files are migrated automatically. The configured round interval is limited to 20–120 seconds.