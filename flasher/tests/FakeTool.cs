// Stands in for the maker's flash_tool.exe, in the folder "sp" of the stand-ins. It says what the real one says (read from its own
// output and from its logs of real phones); what happens is in sp.txt beside it, one word for every time it is called.
using System;
using System.Collections.Generic;
using System.IO;
using System.Threading;

static class FakeTool
{
    static void P(string s) { Console.Write(s.Replace("\n", "\r\n")); Console.Out.Flush(); }

    static int Main(string[] a)
    {
        string dir = AppDomain.CurrentDomain.BaseDirectory, up = Path.Combine(dir, "..") + Path.DirectorySeparatorChar, plan = dir + "sp.txt";
        List<string> all = new List<string>(File.Exists(plan) ? File.ReadAllLines(plan) : new string[0]); string what = all.Count > 0 ? all[0] : "ok"; if (all.Count > 0) { all.RemoveAt(0); File.WriteAllLines(plan, all.ToArray()); }
        File.AppendAllText(up + "calls.txt", "flash_tool " + string.Join(" ", a) + "\n");
        P("Begin\nMediaTek SP Flash Tool v5.1924.00\nInit config from input arguments\nDownload Command::Create\n");
        string scatter = a[Array.IndexOf(a, "-s") + 1]; if (!File.Exists(scatter)) { P("\"" + scatter + "\": file not found\n\nLogger deinited."); return 127; }
        P("Connecting to BROM...\nScanning USB port...\nSearch usb, timeout set as 120000 ms\n"); Thread.Sleep(what == "slow" ? 2500 : 250);
        if (what == "nobody") return Bad("SearchUSBPortPool failed!\nFailed to find USB port\nConnect BROM failed: S_TIMEOUT(1042)\nDisconnect!\n", "S_TIMEOUT (1042)");
        P("USB port detected: \\\\?\\usb#vid_0e8d&pid_2000#5&14013d94&0&5#{a5dcbf10-6530-11d2-901f-00c04fb951ed}\nBROM connected\n");
        if (what == "locked") return Bad("", "STATUS_SEC_AUTH_FILE_NEEDED (0xC0020005)");
        for (int i = 0; i <= 100; i += 25) { P(i + "% of DA has been sent.\n"); Thread.Sleep(10); }
        for (int i = 0; i < 40; i++) P("PMT for part_" + i + ": part_" + i + " [0x00008000-0x00108000]\n");
        if (what == "other") return Bad("PMT changed for <super>: addr<0x30000000>-->addr<0x30000000>, len<0xe0000000>-->len<0x100000000>\nPMT changed for the ROM; it must be downloaded.\n", "S_DL_PMT_ERR_NO_SPACE (5054)");
        for (int i = 0; i <= 100; i += 2)
        {
            P(i + "% of image data has been sent (" + i * 20 + "M of 2000M)\r"); Thread.Sleep(what == "slow" ? 60 : 8);
            if (what == "cut" && i == 40) return Bad("Download failed.\n", "STATUS_DEVICE_CTRL_EXCEPTION (0xC0010001)");
            if (what == "unsigned" && i == 10) return Bad("Download failed.\n", "STATUS_SEC_IMG_HASH_VFY_FAIL (0xC002002C)");
        }
        P("\nDownload Succeeded.\nAll command exec done!\nLogger deinited.");
        if (File.Exists(up + "after.txt")) { File.Copy(up + "after.txt", up + "phone.txt", true); File.WriteAllText(up + "starts.txt", ""); }
        return 0;
    }
    static int Bad(string first, string code) { P(first + "Exception: err_code[1], err_msg[ ERROR : " + code + "\n\n\n[HINT]:\nPlease select a valid authentication file or ask for help.\n]\n\nLogger deinited."); return 1; }
}
