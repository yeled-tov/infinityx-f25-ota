// Where a phone stands, from what it shows on the cable over some time. One look is not enough: a phone that begins to start again and
// again looks, every time, like one that has just been switched on.
using System;
using System.Collections.Generic;

namespace F25Flasher
{
    public enum Stage { Waiting, Nothing, NoDriver, NoPort, Many, Chip, Starting, Loop, Bootloader, Middle, Recovery, Rising, Stuck, Closed, Asks, Offline, Runs }

    public sealed class Watch
    {
        DateTime from, since, chip; Mode last; bool any; readonly List<DateTime> chips = new List<DateTime>();

        // began: how many times it began to start in the last two minutes (FirstSeconds.Began)
        public Stage At(DateTime now, Phone p, int began)
        {
            if (!any) { any = true; from = since = now; last = p.Mode; if (p.Mode == Mode.Chip) chips.Add(now); }
            else if (p.Mode != last) { last = p.Mode; since = now; if (p.Mode == Mode.Chip) chips.Add(now); }
            double t = (now - since).TotalSeconds;
            if (p.Mode == Mode.Chip) chip = now;
            chips.RemoveAll(delegate(DateTime x) { return (now - x).TotalSeconds > 90; });
            switch (p.Mode)
            {
                case Mode.NoDriver: return Stage.NoDriver;
                case Mode.NoPort: return t > 6 ? Stage.NoPort : Stage.Starting;      // Windows puts it in by itself, the first time
                case Mode.Many: return Stage.Many;
                case Mode.Fastboot: return Stage.Bootloader;
                case Mode.Fastbootd: return Stage.Middle;
                case Mode.Recovery: return Stage.Recovery;
                case Mode.Android: return p.Up ? Stage.Runs : t > 300 ? Stage.Stuck : Stage.Rising;
                case Mode.Unauthorized: return Stage.Asks;
                case Mode.Offline: return Stage.Offline;
                case Mode.Starting: return Stage.Starting;
            }
            // the chip alone answers when its program is missing. It does so for a moment after every try, or stays
            if (p.Mode == Mode.Chip && t > 5 || chips.Count > 1 && (now - chip).TotalSeconds < 30) return Stage.Chip;
            if (began >= 3) return Stage.Loop;
            if (p.Mode == Mode.Chip || p.Mode == Mode.First) return Stage.Starting;
            if (p.Mode == Mode.NoDebugging) return Stage.Closed;
            if (began > 0 && t < 45) return Stage.Starting;
            return t > 25 ? Stage.Nothing : Stage.Waiting;
        }
    }
}
