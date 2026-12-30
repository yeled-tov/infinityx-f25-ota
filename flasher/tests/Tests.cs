// The program without a phone and without the internet: Tests.exe files|flash|packs|cuts|back|back2|back3|back4|doctor|window|keep|state|repair|repair2|unlock|google WORK_DIR FAKE_DIR HTTP_BASE [SHOTS_DIR]
// HTTP_BASE is served by tests/server.py. The stand-in phone is described in FAKE_DIR/phone.txt.
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;

namespace F25Flasher
{
    static partial class Tests
    {
        static int bad; static string work, fake, web, shots;
        static void Is(string what, object got, object want) { bool ok = Equals(got, want); if (!ok) bad++; Console.WriteLine((ok ? "ok   " : "FAIL ") + what + (ok ? "" : ": \"" + got + "\" instead of \"" + want + "\"")); }
        static void Yes(string what, bool ok, object more) { if (!ok) bad++; Console.WriteLine((ok ? "ok   " : "FAIL ") + what + (ok ? "" : ": " + more)); }
        static string TroubleOf(Action a) { try { a(); return ""; } catch (Trouble t) { return t.Title; } }

        const string NewPhone = "ro.product.vendor.model=F22Pro;ro.product.model=F22Pro;ro.product.vendor.device=F22Pro;odm.agn.bt_model=F25;ro.board.platform=mt6768;ro.build.version.release=14;ro.build.display.id=F25_v2.0.7;sys.oem_unlock_allowed=1;ro.boot.flash.locked=1;ro.boot.verifiedbootstate=green;ro.boot.slot_suffix=_a";
        const string OurPhone = "ro.product.vendor.model=F22Pro;odm.agn.bt_model=F25;ro.board.platform=mt6768;ro.build.version.release=17;ro.f25.update=22;ro.boot.flash.locked=1;ro.boot.verifiedbootstate=green;sys.oem_unlock_allowed=0;ro.boot.slot_suffix=_a";

        // an F21 Pro: an old one of its maker (its bootloader has the name of many others, so its partitions are looked at), and the newer board
        const string OldF21 = "ro.product.vendor.model=F21 Pro;ro.product.model=F21 Pro;ro.product.vendor.device=k61v1_64_bsp;ro.board.platform=mt6761;ro.build.version.release=11;sys.oem_unlock_allowed=1;ro.boot.flash.locked=1;ro.boot.verifiedbootstate=green;ro.boot.slot_suffix=_a";
        const string RedF21 = "ro.product.vendor.model=F21 Pro;ro.product.model=F21 Pro;ro.product.vendor.device=Android;ro.product.board=AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02;ro.board.platform=mt6761;ro.build.version.release=11;ro.duoqin.build.version=3.0.2;sys.oem_unlock_allowed=1;ro.boot.flash.locked=1";
        const string F21Super = "partition-size:super=100000000", F21Keys = "partition-size:md_udc=169a000", F21Parts = "parts=system_a,product_a,vendor_a,system_b,product_b";

        static void Phone(params string[] lines) { File.WriteAllLines(Path.Combine(fake, "phone.txt"), lines); App.Remove(Path.Combine(fake, "calls.txt")); }
        static string[] Calls { get { string f = Path.Combine(fake, "calls.txt"); return File.Exists(f) ? File.ReadAllLines(f).Where(x => !x.Contains("getvar") && !x.StartsWith("adb shell")).ToArray() : new string[0]; } }
        static string Phones(string k) { foreach (string l in File.ReadAllLines(Path.Combine(fake, "phone.txt"))) if (l.StartsWith(k + "=")) return l.Substring(k.Length + 1); return ""; }

        [STAThread]
        static int Main(string[] a)
        {
            Console.OutputEncoding = System.Text.Encoding.UTF8;
            if (a[0] == "published") { App.Folder = Path.GetFullPath(a[1]); Store.Open(); App.StartLog(); Published(); Console.WriteLine(bad + " failed"); return bad == 0 ? 0 : 1; }
            // pack HOME OUT.tar APK[,APK...] ...: what the program makes of real apps
            if (a[0] == "pack")
            {
                App.Folder = Path.GetFullPath(a[1]);
                for (int i = 3; i < a.Length; i++) { PackApp x = Pack.Add(a[i].Split(','), Pack.Both); Console.WriteLine(x.Package + " | " + x.Title + " | " + x.Version + " | " + x.Files.Length + " | " + x.Size); }
                Console.WriteLine(Pack.Write(Path.GetFullPath(a[2]))); return 0;
            }
            work = Path.GetFullPath(a[1]); fake = Path.GetFullPath(a[2]); web = a[3]; shots = a.Length > 4 ? Path.GetFullPath(a[4]) : null;
            App.Folder = Path.Combine(work, "program"); Pack.Installer = Path.Combine(work, "kosherplay"); Tools.Fixed = fake; Net.Pause = 100; Store.Testing = true;
            App.Sources = new string[] { web + "none/", web + "22/" };
            Store.Open(); App.StartLog();
            if (a[0] == "files") { Files(); Apps(); } else if (a[0] == "flash") Engine(); else if (a[0] == "packs") Packs(); else if (a[0] == "cuts") Cuts(); else if (a[0] == "back") Things(); else if (a[0] == "back2") Things2(); else if (a[0] == "back3") Things3(); else if (a[0] == "back4") Things4(); else if (a[0] == "google") Google(); else if (a[0] == "keep") KeepWindow(); else if (a[0] == "doctor") DoctorEngine(); else if (a[0] == "state") StateWindow(); else if (a[0] == "repair") RepairWindow(); else if (a[0] == "repair2") RepairMore(); else if (a[0] == "unlock") UnlockWindow(); else Window();
            Console.WriteLine(bad + " failed");
            return bad == 0 ? 0 : 1;
        }

        // the version that is really published, as the program of a shop gets it: 1.7 GB, unpacked to 3.9
        static void Published()
        {
            DateTime from = DateTime.Now; string last = "";
            Store.Step show = delegate(string what, double part, string more) { string l = what + " " + (int)(part * 10) * 10 + "%"; if (l != last) Console.WriteLine("   " + (last = l)); return true; };
            Is("this program is the newest one", Store.NewProgram(), null);
            SystemVersion v = Store.Newest();
            Is("a version is published", v != null, true); if (v == null) return;
            Console.WriteLine("   " + v.Title + ", " + v.Url);
            v = Store.Fetch(v, show);
            Is("it is ready", File.Exists(v.Image) && new FileInfo(v.Image).Length == v.ImageSize, true);
            Store.Checked = null; Store.Check(v, show);          // read whole again, as when the program is opened the next time
            Is("and whole", Store.Checked, v.Image);
            SystemVersion here = Store.Here();
            Is("the next phone uses the same file", here == null ? 0 : here.Update, v.Update);
            Console.WriteLine("   it took " + (int)(DateTime.Now - from).TotalSeconds + " seconds");
        }

        static void Files()
        {
            foreach (string l in File.ReadAllLines(Path.Combine(work, "xz", "files.txt")))
            {
                string[] p = l.Split(' '); string got;
                using (System.Security.Cryptography.SHA256 h = System.Security.Cryptography.SHA256.Create())
                    try { XzReader.Unpack(Path.Combine(work, "xz", p[0]), delegate(byte[] b, int n) { h.TransformBlock(b, 0, n, b, 0); }, delegate(long at) { return true; }); h.TransformFinalBlock(new byte[0], 0, 0); got = App.Hex(h.Hash); }
                    catch (InvalidDataException) { got = "bad"; } catch (EndOfStreamException) { got = "bad"; }
                Is("unpacking " + p[0], got, p[1]);
            }
            Store.Step quiet = delegate { return true; };
            Is("nothing is here at first", Store.Here(), null);
            SystemVersion v = Store.Newest();
            Is("the version that was published", v == null ? 0 : v.Update, 22);
            // the server cuts the first download in the middle, and the second one goes on from there
            double most = 0; bool back = false;
            Store.Fetch(v, delegate(string w, double part, string m) { if (part < most - 0.001) back = true; most = Math.Max(most, part); return true; });
            Yes("the bar only grows", !back && most > 0.99, most);
            SystemVersion h22 = Store.Here();
            Is("it is here", h22 == null ? 0 : h22.Update, 22);
            Is("whole", App.Hash(h22.Image, null), v.ImageSha);
            Yes("the server was asked to go on from the middle", Net.Text(web + "log").Contains("bytes="), Net.Text(web + "log"));
            Is("the packed file is gone", Directory.GetFiles(Path.Combine(App.Folder, "download")).Length, 0);
            // stopping, and going on
            App.Sources = new string[] { web + "none/", web + "23/" };
            SystemVersion v23 = Store.Newest(); int steps = 0;
            try { Store.Fetch(v23, delegate(string w, double part, string m) { return ++steps < 2; }); Is("it stops", 1, 0); } catch (OperationCanceledException) { Is("it stops", 0, 0); }
            Is("the version before is still here", Store.Here().Update, 22);
            Store.Fetch(v23, quiet);
            Is("the new one replaces it", Store.Here().Update + " " + Directory.GetDirectories(Path.Combine(App.Folder, "versions")).Length, "23 1");
            // damaged on the server, damaged on the disk
            App.Sources = new string[] { web + "bad/" };
            Is("a damaged download is refused", TroubleOf(delegate { Store.Fetch(Store.Newest(), quiet); }), "הקובץ שירד לא תקין");
            Is("and the good version stays", Store.Here().Update, 23);
            Store.Checked = null; SystemVersion here = Store.Here(); Store.Check(here, quiet); Is("the check of a good file", Store.Checked, here.Image);
            using (FileStream f = new FileStream(here.Image, FileMode.Open)) { f.Position = 700000; f.WriteByte(77); }
            Store.Checked = null; Is("a file that changed on the disk is found", TroubleOf(delegate { Store.Check(here, quiet); }), "הקובץ במחשב נפגם");
            Is("and is not used any more", Store.Here(), null);
            // a file of the person
            SystemVersion own = Store.Own(Path.Combine(work, "www", "23", "f25-23.img.xz"), v23, quiet);
            Is("a file that was published is known", own.Update + " " + (own.ImageSha == v23.ImageSha), "23 True");
            Is("another file is not taken for a system", TroubleOf(delegate { Store.Own(Path.Combine(work, "xz", "mixed-6.xz"), v23, quiet); }), "זה לא קובץ של המערכת");
            // the other phone has versions of its own
            Kind.Now = Kind.F21; App.Sources = new string[] { web + "none/", web + "22/" };
            Is("nothing for the F21 is here", Store.Here(), null); Is("nor published in an old update", Store.Newest(), null);
            App.Sources = new string[] { web + "22/", web + "23/" };
            SystemVersion v21 = Store.Newest(); Yes("its file", v21 != null && v21.Url.Contains("f21-23"), v21 == null ? "" : v21.Url);
            Store.Fetch(v21, quiet); SystemVersion h21 = Store.Here(); Yes("is kept beside those of the F25", h21 != null && h21.Image.Contains("F21") && h21.ImageSha == v21.ImageSha, h21 == null ? "" : h21.Image);
            Kind.Now = Kind.F25; Is("and is none of them", Store.Here(), null);
            // no internet
            App.Sources = new string[] { "http://127.0.0.1:9/" };
            Is("without the internet", TroubleOf(delegate { Store.Newest(); }), "אין חיבור לאינטרנט");
            App.Sources = new string[] { web + "none/", web + "22/" };
        }

        static string Sample(string name) { return Path.Combine(work, "apk", name); }
        static string Said(PackApp a) { return a.Package + "|" + a.Title + "|" + a.Version + "|" + a.Editions + "|" + a.Files.Length; }

        // the apps for a blocked phone
        static void Apps()
        {
            Is("no apps at first", Pack.All().Count, 0);
            Is("an app in parts, with a name in Hebrew", Said(Pack.Add(new string[] { Sample("luach-arm64.apk"), Sample("luach.apk") }, Pack.Both)), "org.example.luach|לוח שנה|9.1|34|2");
            Is("one without Hebrew", Said(Pack.Add(new string[] { Sample("notes.apk") }, Pack.Camera)), "org.example.notes|Notes|4|3|1");
            Is("a player in one file with its parts: without those for other processors, and only where there is a player", Said(Pack.Add(new string[] { Sample("player.apk_") }, Pack.Both)), "org.example.player|Player|1.14|3a|2"); Pack.Drop(Pack.All().Find(x => x.Package == "org.example.player"));
            Is("a name inside the app itself", Said(Pack.Add(new string[] { Sample("siddur.apk") }, Pack.Both)), "org.example.siddur|סידור|3.1.11|34|1");
            Is("one that says no name", Said(Pack.Add(new string[] { Sample("no-name.apk") }, Pack.Both)), "org.example.bare|org.example.bare|1|34|1");
            Is("only a part of an app", TroubleOf(delegate { Pack.Add(new string[] { Sample("luach-arm64.apk") }, Pack.Both); }), "זה רק חלק מאפליקציה");
            Is("two apps at once", TroubleOf(delegate { Pack.Add(new string[] { Sample("notes.apk"), Sample("siddur.apk") }, Pack.Both); }), "אלה קבצים של שתי אפליקציות");
            foreach (string x in new string[] { "not-an-app.apk", "zip.apk" }) Is("not an app: " + x, TroubleOf(delegate { Pack.Add(new string[] { Sample(x) }, Pack.Both); }), "זה לא קובץ של אפליקציה");
            Pack.Add(new string[] { Sample("notes.apk") }, Pack.Both); Is("the same one again takes its place", Pack.All().Count + " " + Pack.All().Find(delegate(PackApp a) { return a.Package == "org.example.notes"; }).Editions, "4 34");
            Pack.For(Pack.All().Find(delegate(PackApp a) { return a.Package == "org.example.notes"; }), Pack.Camera);
            string f = Path.Combine(work, "apps.tar"); long size = Pack.Write(f);
            Is("whole megabytes, as a partition is", size % (1 << 20) + " " + (size == new FileInfo(f).Length), "0 True");
            // as the phone reads it (tests/all.py asks a real tar too)
            byte[] b = File.ReadAllBytes(f); List<string> names = new List<string>(); bool sums = true;
            for (int o = 0; b[o] != 0; )
            {
                int sum = 0; for (int i = 0; i < 512; i++) sum += i >= 148 && i < 156 ? 32 : b[o + i];
                sums &= Convert.ToInt32(System.Text.Encoding.ASCII.GetString(b, o + 148, 6), 8) == sum;
                names.Add(System.Text.Encoding.ASCII.GetString(b, o, 100).TrimEnd('\0')); o += 512 + (Convert.ToInt32(System.Text.Encoding.ASCII.GetString(b, o + 124, 11), 8) + 511) / 512 * 512;
            }
            Is("its files", string.Join(" ", names.OrderBy(x => x, StringComparer.Ordinal)), "f25apps org.example.bare/0.apk org.example.luach/0.apk org.example.luach/1.apk org.example.notes/0.apk org.example.siddur/0.apk"); Yes("their sums", sums, "");
            string index = System.Text.Encoding.ASCII.GetString(b, 512, 8192).TrimEnd('\0');
            Is("what it says", string.Join(" ", index.Split('\n').Where(x => x != "").Select(x => x.Contains("org.") ? x.Substring(0, x.LastIndexOf(' ')) : x).OrderBy(x => x, StringComparer.Ordinal)), "3 org.example.notes 34 org.example.bare 34 org.example.luach 34 org.example.siddur f25apps 1");
            // little room: a player first, then as many as go in, KosherPlay's app last
            foreach (string x in new string[] { "player.apk_", "office.apk", "shop.apk" }) Pack.Add(new string[] { Sample(x) }, Pack.Both);
            foreach (long room in new long[] { 0, 1, 3, 9 })
            {
                List<PackApp> left = new List<PackApp>(), fit = Pack.Fit(Pack.All(), room << 20, left);
                Is("in " + room + " MB", fit.Count + "+" + left.Count + " " + (fit.Count > 0 ? fit[0].Package + " " + (Pack.Write(f, fit) <= room << 20) : ""), room == 0 ? "0+7 " : room == 9 ? "7+0 org.example.player True" : "6+1 org.example.player True");
                if (room == 1) Is("the big one stays out", left[0].Package, "org.example.office");
            }
            foreach (PackApp a in Pack.All()) App.Remove(a.Dir); Is("and none again", Pack.All().Count, 0);
        }

        // the real tools and the real driver, from Google's address
        static void Google()
        {
            Tools.Fixed = null;
            Is("no tools yet", Tools.Ready, false);
            Tools.Fetch(delegate { return true; });
            Is("Google's tools are here", Tools.Ready, true);
            Yes("they run", Cli.Adb(20, "version").Text.Contains("Android Debug Bridge") && Cli.Fastboot(20, "--version").Text.Contains("fastboot version"), "");
            Is("no phone", Look.Now().Mode, Mode.None);
            Is("the driver is accepted by Windows", Tools.InstallDriver() && Tools.DriverHere, true);
            Cli.Quiet();
        }

        static SystemVersion Version()
        {
            string f = Path.Combine(work, "flash.img"); if (!File.Exists(f)) File.WriteAllBytes(f, new byte[4096]);
            return new SystemVersion { Update = 23, Image = f, ImageSize = 4096 };
        }

        static bool? packed; static List<PackApp> left;
        static string Flash(bool erase, out string seen)
        {
            Phone p = Look.Now(); Look.Details(p); List<string> s = new List<string>(); string r;
            Flasher f = new Flasher(p, Version(), erase, null); double last = 0; int at = -1;
            f.Say = delegate(int i, double part, string t) { if (i < at) s.Add("back"); if (i == at && part < last - 0.001 && part != 0) s.Add("less"); at = i; last = part; };
            f.Wants = delegate(Need n) { s.Add(n.ToString()); };
            try { f.Work(); r = "done"; } catch (Trouble t) { r = t.Title + (f.Touched ? " (touched)" : ""); }
            seen = string.Join(",", s); packed = f.Packed; left = f.Left; return r;
        }

        static void Engine()
        {
            string seen, wipe = "fastboot --disable-verity --disable-verification flash vbmeta";
            Phone("mode=device", "props=" + NewPhone);
            Phone p = Look.Now(); Look.Details(p);
            Is("a new phone", p.Mode + " " + (p.Is == Kind.F25) + " " + p.Ours + " " + p.Release + " " + p.Battery + " " + p.Unlocked + " " + p.UnlockAllowed + " " + p.Accounts, "Android True False 14 80 False True 0");
            Is("is flashed", Flash(true, out seen), "done");
            Is("after one press", seen, "VolumeUp,Nothing");
            string calls = string.Join("\n", Calls); Console.WriteLine(calls);
            string[] order = { "adb reboot bootloader", "fastboot flashing get_unlock_ability", "fastboot flashing unlock", wipe, "  8388608 41-56-42-30", "fastboot erase userdata", "fastboot erase md_udc", "fastboot flash md_udc", "  23699456 ", "fastboot reboot fastboot",
                               "fastboot delete-logical-partition product_a", "fastboot delete-logical-partition system_ext_a", "fastboot flash system ", "fastboot resize-logical-partition system_a 6442450944", "fastboot resize-logical-partition system_a 5905580032", "fastboot reboot" };
            int from = 0; string missing = "";
            foreach (string o in order) { int i = calls.IndexOf(o, from, StringComparison.Ordinal); if (i < 0) { missing = o; break; } from = i + 1; }
            Is("in this order", missing, "");
            Is("and nothing else", Calls.Length, order.Length);

            Phone("mode=device", "props=" + OurPhone, "locked=no", "slot=b", "parts=system_b,vendor_b");
            Is("a phone of ours is updated", Flash(false, out seen), "done");
            calls = string.Join("\n", Calls);
            Yes("and keeps everything", !calls.Contains("erase") && !calls.Contains("vbmeta") && !calls.Contains("md_udc") && !calls.Contains("unlock") && !calls.Contains("delete"), calls);
            Yes("in the partition it runs from", calls.Contains("system_b 6442450944"), calls);

            Phone("mode=device", "props=" + NewPhone, "product=k68v1_64");
            Is("another phone is refused", Flash(true, out seen), "הטלפון הזה הוא לא F25");
            Is("and nothing was written to it", string.Join(",", Calls), "adb reboot bootloader,fastboot reboot");
            // the F21
            Phone("mode=device", "props=" + OldF21, "product=k61v1_64_bsp", F21Super, F21Keys, F21Parts);
            Is("an F21 is refused while an F25 was chosen", Flash(true, out seen), "הטלפון הזה הוא לא F25");
            Is("and nothing was written to it", string.Join(",", Calls), "adb reboot bootloader,fastboot reboot");
            Kind.Now = Kind.F21;
            Phone("mode=device", "props=" + OldF21, "product=k61v1_64_bsp", F21Super, F21Keys, F21Parts);
            p = Look.Now(); Look.Details(p); Is("an F21", p.Mode + " " + (p.Is == Kind.F21) + " " + p.Ours + " " + p.Release, "Android True False 11");
            Is("is flashed", Flash(true, out seen), "done");
            calls = string.Join("\n", Calls); Console.WriteLine(calls);
            order = new string[] { "adb reboot bootloader", "fastboot flashing get_unlock_ability", "fastboot flashing unlock", wipe, "  8388608 41-56-42-30", "fastboot erase userdata", "fastboot erase md_udc", "fastboot flash md_udc", "  23699456 ", "fastboot reboot fastboot",
                               "fastboot delete-logical-partition product_a", "fastboot delete-logical-partition product_b", "fastboot delete-logical-partition system_b", "fastboot flash system ", "fastboot reboot" };
            from = 0; missing = "";
            foreach (string o in order) { int i = calls.IndexOf(o, from, StringComparison.Ordinal); if (i < 0) { missing = o; break; } from = i + 1; }
            Is("in this order", missing, ""); Is("and nothing else", Calls.Length, order.Length);
            // the newer phone of that name: only one that is open, and that has room
            Is("the maker's 3.0.2 leaves room for our system, its 2.0.1 does not, and a bigger system would not fit", Flasher.Enough(327831552, 3426746368) + " " + Flasher.Enough(497827840, 3426746368) + " " + Flasher.Enough(327831552, 3426746368 + 2 * 1048576), "True False False");
            foreach (string[] x in new string[][] { new string[] { "product=AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02" }, new string[] { "product=k61v1_64_bsp", "partition-size:super=e0000000", F21Keys } })
            {
                Phone(new string[] { "mode=fastboot", "parts=system_a,vendor_a" }.Concat(x).ToArray());
                Is("a locked one is refused", Flash(true, out seen), "ה־F21 עם השקע האדום נעול"); Is("and nothing was written to it", string.Join(",", Calls), "fastboot reboot");
                Phone(new string[] { "mode=fastboot", "locked=no", "parts=system_a,vendor_a", "size-vendor_a=0xDFF00000" }.Concat(x).ToArray());
                Is("an open one without room is refused", Flash(true, out seen), "אין מקום בטלפון"); Is("before anything is erased", string.Join(",", Calls), "fastboot reboot fastboot,fastboot reboot");
                Phone(new string[] { "mode=fastboot", "locked=no", "parts=system_a,vendor_a" }.Concat(x).ToArray());
                Is("nor one that does not say", Flash(true, out seen), "אין מקום בטלפון"); Is("and nothing is erased", string.Join(",", Calls), "fastboot reboot fastboot,fastboot reboot");
                Phone(new string[] { "mode=fastboot", "locked=no", "parts=system_a,product_a,vendor_a,system_b", "size-vendor_a=0x138A5000" }.Concat(x).ToArray());
                Is("an open one with room is flashed", Flash(true, out seen), "done"); calls = string.Join("\n", Calls); from = 0; missing = "";
                foreach (string o in new string[] { "fastboot reboot fastboot", "fastboot reboot bootloader", wipe, "fastboot erase userdata", "fastboot flash md_udc", "fastboot reboot fastboot", "fastboot delete-logical-partition product_a", "fastboot delete-logical-partition system_b", "fastboot flash system ", "fastboot reboot" })
                { int i = calls.IndexOf(o, from, StringComparison.Ordinal); if (i < 0) { missing = o; break; } from = i + 1; }
                Is("in the right order", missing, ""); Yes("and the maker's part stays", !calls.Contains("vendor"), calls);
                // the apps for a kosher phone, as many as there is room for
                Phone(new string[] { "mode=fastboot", "locked=no", "parts=system_a,vendor_a", "size-vendor_a=0x" + (F25Flasher.Phone.NewerRoom - (2 << 20)).ToString("X") }.Concat(x).ToArray());
                foreach (string y in new string[] { "office.apk", "player.apk_", "notes.apk" }) Pack.Add(new string[] { Sample(y) }, Pack.Both);
                Is("one with room for some of the apps", Flash(true, out seen) + " " + packed + " " + string.Join(",", left.Select(y => y.Package)), "done True org.example.office"); Yes("gets a partition of what goes in", string.Join("\n", Calls).Contains("create-logical-partition f25apps 1048576"), string.Join(",", Calls));
                foreach (PackApp y in Pack.All()) if (y.Package != "org.example.office") App.Remove(y.Dir);
                Phone(new string[] { "mode=fastboot", "locked=no", "parts=system_a,vendor_a", "size-vendor_a=0x" + (F25Flasher.Phone.NewerRoom - (1 << 20)).ToString("X") }.Concat(x).ToArray());
                Is("one with room for none", Flash(true, out seen) + " " + packed, "done False"); Yes("gets none", !string.Join("\n", Calls).Contains("create-logical-partition f25apps"), string.Join(",", Calls)); foreach (PackApp y in Pack.All()) App.Remove(y.Dir);
            }
            Phone("mode=device", "props=" + RedF21); p = Look.Now(); Look.Details(p); Is("it is known while Android runs too", p.Newer + " " + (p.Is == Kind.F21), "True True");
            Yes("and the report says what it is", File.ReadAllText(App.LogFile).Contains("ro.duoqin.build.version=3.0.2"), "");
            Phone("mode=device", "props=" + OldF21); p = Look.Now(); Look.Details(p); Is("the older one is not taken for it", p.Newer, false);
            Phone("mode=fastboot", "locked=no", "product=k61v1_64_bsp", "partition-size:super=c0000000", F21Keys);
            Is("another phone with the same chip is refused", Flash(true, out seen), "הטלפון הזה הוא לא F21"); Is("and nothing was written to it either", string.Join(",", Calls), "fastboot reboot");
            Phone("mode=device", "props=" + NewPhone); Is("nor is an F25 flashed as an F21", Flash(true, out seen), "הטלפון הזה הוא לא F21");
            Kind.Now = Kind.F25;

            Phone("mode=device", "props=" + NewPhone, "allowed=no");
            Is("a phone that does not allow it", Flash(true, out seen), "צריך להרשות את הפתיחה בטלפון");
            Yes("is started again as it was", Calls.Last() == "fastboot reboot" && seen == "", string.Join(",", Calls));
            Phone("mode=device", "props=" + NewPhone, "answer=no");
            Is("somebody pressed no", Flash(true, out seen), "הפתיחה לא אושרה בטלפון");
            Yes("and nothing was erased", !string.Join("\n", Calls).Contains("erase"), string.Join(",", Calls));
            Phone("mode=device", "props=" + NewPhone);
            Is("a locked phone cannot only be updated", Flash(false, out seen), "הטלפון נעול");
            Phone("mode=fastboot", "locked=no", "soc=no");
            Is("a weak battery", Flash(true, out seen), "הסוללה חלשה מדי");

        }

        static void Packs()
        {
            string seen;
            // the apps for a blocked phone: after the system, before the system gets the rest of the room
            foreach (string x in new string[] { "siddur.apk", "notes.apk" }) Pack.Add(new string[] { Sample(x) }, Pack.Both);
            Phone("mode=device", "props=" + NewPhone); Is("a phone with apps", Flash(true, out seen) + " " + packed, "done True");
            string[] order = { "fastboot delete-logical-partition system_ext_a", "fastboot flash system ", "fastboot create-logical-partition f25apps 1048576", "fastboot flash f25apps ", "  1048576 66-32-35-61", "fastboot resize-logical-partition system_a 6442450944", "fastboot reboot" };
            string calls = string.Join("\n", Calls), missing = ""; int from = 0; foreach (string o in order) { int i = calls.IndexOf(o, from, StringComparison.Ordinal); if (i < 0) { missing = o; break; } from = i + 1; } Is("they come after the system", missing, "");
            Phone("mode=device", "props=" + OurPhone, "locked=no", "parts=system_a,vendor_a,f25apps"); Is("a phone that had others", Flash(false, out seen) + " " + packed, "done True");
            calls = string.Join("\n", Calls); Yes("they go before the system comes", calls.IndexOf("delete-logical-partition f25apps") > 0 && calls.IndexOf("delete-logical-partition f25apps") < calls.IndexOf("flash system") && !calls.Contains("erase"), calls);
            Phone("mode=device", "props=" + OurPhone, "locked=no", "fail=create-logical-partition", "text=FAILED (remote: 'Not enough space')"); Is("a phone without room for them", Flash(true, out seen) + " " + packed, "done False"); Yes("nothing is written to a partition that is not there", !string.Join("\n", Calls).Contains("flash f25apps"), "");
            Phone("mode=device", "props=" + OurPhone, "locked=no", "fail=flash f25apps", "text=FAILED (remote: 'something')"); Is("one that does not take them", Flash(true, out seen) + " " + packed, "done False"); Yes("keeps no half of them", Calls.Any(x => x == "fastboot delete-logical-partition f25apps"), string.Join(",", Calls));
            Phone("mode=device", "props=" + OurPhone, "locked=no", "fail=flash f25apps", "text=FAILED (Write to device failed (No such device))", "lost=1"); Is("the cable, in the middle of them", Flash(true, out seen), "החיבור לטלפון נקטע (touched)");
            foreach (PackApp a in Pack.All()) App.Remove(a.Dir);
            Phone("mode=device", "props=" + OurPhone, "locked=no", "parts=system_a,vendor_a,f25apps"); Is("no apps on this computer", Flash(false, out seen) + " " + packed, "done "); Yes("an update leaves those of the phone", !string.Join("\n", Calls).Contains("f25apps"), string.Join(",", Calls));
            Phone("mode=device", "props=" + OurPhone, "locked=no", "parts=system_a,vendor_a,f25apps"); Flash(true, out seen); Yes("a phone that starts afresh has none", string.Join("\n", Calls).Contains("delete-logical-partition f25apps"), string.Join(",", Calls));
        }

        static void Cuts()
        {
            string seen;
            Phone("mode=fastboot", "locked=no", "cut=7");
            Is("the cable was pulled out in the middle", Flash(true, out seen), "החיבור לטלפון נקטע (touched)");
            Phone(File.ReadAllLines(Path.Combine(fake, "phone.txt")).Select(x => x.StartsWith("mode=") ? "mode=fastbootd" : x).ToArray());
            Is("connected again it goes from the beginning", Flash(true, out seen), "done");
            Yes("with the check of the phone", Calls[0] == "fastboot reboot bootloader" && string.Join("\n", Calls).Contains("erase userdata"), string.Join(",", Calls));
            Phone("mode=fastboot", "locked=no", "fail=md_udc", "times=3");
            Is("a phone that takes the small word only at the third time", Flash(true, out seen), "done");
            Phone("mode=fastboot", "locked=no", "fail=md_udc", "times=9");
            Is("a phone that never takes it would not start twice: it is not flashed", Flash(true, out seen), "ההכנה של הטלפון נכשלה (touched)");
            Phone("mode=fastboot", "locked=no", "fail=erase userdata");
            Is("a phone that does not erase", Flash(true, out seen), "המחיקה נכשלה (touched)");
            Phone("mode=fastboot", "locked=no", "fail=flash system", "text=FAILED (remote: 'Not enough space to resize partition')");
            Is("no room", Flash(true, out seen), "אין בטלפון מקום למערכת (touched)");
            Phone("mode=device", "two=1", "props=" + NewPhone); Is("two phones", Look.Now().Mode, Mode.Many);
            Phone("mode=unauthorized"); Is("a phone that asks", Look.Now().Mode, Mode.Unauthorized);
            Phone("mode=none"); File.WriteAllText(Path.Combine(fake, "usb.txt"), "NoDebugging"); Is("a phone without debugging", Look.Now().Mode, Mode.NoDebugging); File.Delete(Path.Combine(fake, "usb.txt"));
            Is("the report has no serial number", File.ReadAllText(App.LogFile).Contains("F25TEST00001"), false);
            Is("and no account", File.ReadAllText(App.LogFile).Contains("somebody"), false);
        }
    }
}
