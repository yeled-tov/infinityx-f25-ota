// The program without a phone and without the internet: Tests.exe files|flash|cuts|window|google WORK_DIR FAKE_DIR HTTP_BASE [SHOTS_DIR]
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
        const string F21Super = "partition-size:super=100000000", F21Keys = "partition-size:md_udc=169a000", F21Parts = "parts=system_a,product_a,vendor_a,system_b,product_b";

        static void Phone(params string[] lines) { File.WriteAllLines(Path.Combine(fake, "phone.txt"), lines); App.Remove(Path.Combine(fake, "calls.txt")); }
        static string[] Calls { get { string f = Path.Combine(fake, "calls.txt"); return File.Exists(f) ? File.ReadAllLines(f).Where(x => !x.Contains("getvar") && !x.StartsWith("adb shell")).ToArray() : new string[0]; } }
        static string Phones(string k) { foreach (string l in File.ReadAllLines(Path.Combine(fake, "phone.txt"))) if (l.StartsWith(k + "=")) return l.Substring(k.Length + 1); return ""; }

        [STAThread]
        static int Main(string[] a)
        {
            Console.OutputEncoding = System.Text.Encoding.UTF8;
            if (a[0] == "published") { App.Folder = Path.GetFullPath(a[1]); Store.Open(); App.StartLog(); Published(); Console.WriteLine(bad + " failed"); return bad == 0 ? 0 : 1; }
            work = Path.GetFullPath(a[1]); fake = Path.GetFullPath(a[2]); web = a[3]; shots = a.Length > 4 ? Path.GetFullPath(a[4]) : null;
            App.Folder = Path.Combine(work, "program"); Tools.Fixed = fake; Net.Pause = 100; Store.Testing = true;
            App.Sources = new string[] { web + "none/", web + "22/" };
            Store.Open(); App.StartLog();
            if (a[0] == "files") Files(); else if (a[0] == "flash") Engine(); else if (a[0] == "cuts") Cuts(); else if (a[0] == "google") Google(); else Window();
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

        static string Flash(bool erase, out string seen)
        {
            Phone p = Look.Now(); Look.Details(p); List<string> s = new List<string>(); string r;
            Flasher f = new Flasher(p, Version(), erase, null); double last = 0; int at = -1;
            f.Say = delegate(int i, double part, string t) { if (i < at) s.Add("back"); if (i == at && part < last - 0.001 && part != 0) s.Add("less"); at = i; last = part; };
            f.Wants = delegate(Need n) { s.Add(n.ToString()); };
            try { f.Work(); r = "done"; } catch (Trouble t) { r = t.Title + (f.Touched ? " (touched)" : ""); }
            seen = string.Join(",", s); return r;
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
            Phone("mode=fastboot", "locked=no", "product=AGN_3224WPA_F21PRO_C3BW_MV3224_P0_V02", "parts=system_a,vendor_a"); Is("the newer board of it too", Flash(true, out seen), "done");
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

        static void Cuts()
        {
            string seen;
            Phone("mode=fastboot", "locked=no", "cut=7");
            Is("the cable was pulled out in the middle", Flash(true, out seen), "החיבור לטלפון נקטע (touched)");
            Phone(File.ReadAllLines(Path.Combine(fake, "phone.txt")).Select(x => x.StartsWith("mode=") ? "mode=fastbootd" : x).ToArray());
            Is("connected again it goes from the beginning", Flash(true, out seen), "done");
            Yes("with the check of the phone", Calls[0] == "fastboot reboot bootloader" && string.Join("\n", Calls).Contains("erase userdata"), string.Join(",", Calls));
            Phone("mode=fastboot", "locked=no", "fail=md_udc", "times=9");
            Is("a phone that refuses the small word is flashed too", Flash(true, out seen), "done");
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
