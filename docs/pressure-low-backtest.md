# Might be pressure: backtest

29 Dec 2026, `tools/backtest/PressureBacktest.java`, which replays readings and boluses through `Pressure.java`
and the glance. Nights are 23:00 to 08:00.

Rule: 1.5 or more below the highest reading of the last 8 min, the 25 min before that peak not already falling
(0.04 a minute), no bolus in the last 2.5 h.

| | nights | cliffs |
|---|---|---|
| Dexcom G7 (8 Oct to 25 Dec) | 79 | 1 |
| Libre 3 Plus (from 25 Dec 15:00) | 4 | 7 |

Five of the eight climbed 2.4 or more again within 30 min of their lowest reading; the other three came back 0.3 to 0.7.

Limits: no fingersticks, so none of these is confirmed as pressure. Only 4 Libre nights and one sensor. Dexcom reports
every 5 min, so an 8 min window sees a single step there and catches fewer cliffs than on the Libre's 1 min readings:
the 1 in 79 flatters the rule. That is why it only adds words and never holds a low warning.
