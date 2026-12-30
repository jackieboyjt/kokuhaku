# The scare director (v2)

`com.kokuhaku.game.ScareDirector` paces every scare in the game, per player. Ask it before a scare fires, and tell it
when one did. The month then builds properly: quiet in week 1, relentless in week 4, harder on a harder difficulty, and
more often again for anyone who picked Insane in Settings.

```java
if (ScareDirector.mayFire(p, s, ScareDirector.Kind.SCARE)) {
    // ... play it ...
    ScareDirector.fired(p, ScareDirector.Kind.SCARE);
}
```

## Kinds

| Kind        | Cost | Base gap | Use it for                                                     |
|-------------|------|----------|----------------------------------------------------------------|
| `AMBIENT`   | 0    | 20 s     | A whisper, a creak, a knock. Has its own gap, costs nothing.   |
| `SCARE`     | 1    | 60 s     | Something seen or heard that stops you: a figure, a sting.     |
| `JUMPSCARE` | 2    | 150 s    | Her face in yours (`Fx.jumpscare`, `Fx.face`).                 |
| `SET_PIECE` | 3    | 240 s    | A signature moment: the fake crash, the window, the lights.    |

## What `mayFire(p, s, kind)` checks

- The run is playing and it's still the month.
- No overlaps: not in any scene (`RunManager.inScene`: a cutscene, a held clock, a scene of their own, a ghost, the
  figure at the corner), not waiting on a dialogue answer, not in a lesson.
- Not in the quiet after a scare (`RunManager.hushed`). `AMBIENT` ignores this on Insane.
- The gap since this player's last non-ambient scare: the kind's base gap x 1.5 / 1.2 / 1 / 0.7 by week, x 1.6 on
  Calm, x 0.5 on Insane.
- Today's budget: (2 / 4 / 6 / 9 by week, + 0..3 by difficulty) x 0.5 Calm / 1 Normal / 2 Insane.

`mayFire` spends nothing. `fired(p, kind)` records it and spends the cost; call it only when the scare really played.
`JUMPSCARE` and `SET_PIECE` also start the quiet after a scare (`RunManager.hush`), which holds off the older scares
too, and may (rarely, once a run, never on Calm) be followed by the fake crash once things have settled.

## Helpers

- `ScareDirector.level(p)`: the player's Scares setting as the server knows it (`CALM`, `NORMAL`, `INSANE`). The client
  sends it on joining and whenever it changes (`Net.SCARES`). Also `insane(p)` and `calm(p)`.
- `ScareDirector.week(s)`: 1 to 4 (days 29 and 30 count as week 4).
- `ScareDirector.rate(p, s)`: a multiplier for your own chance rolls, about 0.2 to 4.5, by week, difficulty and setting.
- `ScareDirector.budget(p, s)` and `left(p, s)`: today's points.

## Faces mid-run

A jumpscare face shows a skin. Her own face in the middle of the month gives the mystery away, so the set pieces use
`SetPieces.face(fx, s, ticks)`: a girl who's already dead, with her mouth wrong, or if nobody's died yet, only the
shape of a head (`Fx.Face.SILHOUETTE`). Consider the same for any scare before the ending.

## Developer stage

`KOKUHAKU_STAGE=v2director` logs what the director makes of you every ten seconds for two minutes.
