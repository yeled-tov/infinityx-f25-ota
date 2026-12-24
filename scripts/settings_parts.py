#!/usr/bin/env python3
"""Every page of this Settings that can be opened from outside (by a shortcut, a widget, another app) and leads to something an
edition may block, with the block it belongs to. f25ed.sh switches these pages off as long as the block is in force: a row
that is hidden is not enough, the page behind it must not open either.

usage: settings_parts.py AAPT2 Settings.apk > f25-parts        lines of "BLOCK package/class"
The names of the blocks are those of f25ed.sh, and:
    offline  there is no way to the internet at all          strict   a kosher phone
    locked   every phone that is not an open one
The pages of the SIM (calls, VoLTE, networks, access points) are no block's: only the mobile data is blocked.
"""
import re
import subprocess
import sys

PKG = 'com.android.settings'
# the first line that fits decides, so what must stay comes first
RULES = [
    ('-', r'FallbackHome|SimDialog|ChooseSim|SimOnboarding|FactoryReset'         # a reset is a matter of its own code
          r'|(?<!Reset)MobileNetwork|\bApn|\$Apn|NetworkSelect|CellularSecurity|Satellite|NetworkDashboard|SearchResultTrampoline|SettingsSpaSearch'),
    ('no_hotspot', r'Tether'),
    ('no_wifi', r'[Ww]i[Ff]i|SavedAccessPoint|AccessPoint|NetworkProviderSettings|AddAppNetworks|WepNetwork|\$ScanningSettings|SettingsPanel'),
    ('no_vpn', r'[Vv]pn|PrivateDns'),
    ('no_data', r'DataUsage|DataSaver|BillingCycle'),
    ('offline', r'NetworkSetup|HelpTrampoline|SupportDashboard|ContextualCard'),
    ('no_bluetooth', r'[Bb]lue[Tt]ooth|ConnectedDevice|HearingDevices|AudioStream|AudioSharing|DevicePicker'),
    ('no_accounts', r'Account(?!ability)|UserBackup'),
    ('no_apk', r'ExternalSources'),
    ('no_usb', r'UsbDetails|StorageWizard|PublicVolume|PrivateVolume'),
    ('no_location', r'LocationSettings'),
    ('no_time', r'DateTimeSettings'),
    ('no_gms', r'ContentProtection'),          # its scan sends to Google
    ('no_reset', r'ResetDashboard|ResetMobileNetwork'),
    ('locked', r'CreateShortcut|UserSettings|ClonedApps|ManagedProfile|InteractAcrossProfiles|DSU|WebViewAppPicker|WebViewImpl|TestingSettings'
               r'|BugReport|Bugreport|Launchpad|SliceDeepLink|EMBED|DeepLinkHomepageActivity$|\.ActivityPicker|Memtag|PrivateSpace|privatespace'),
    ('strict', r'supervision\.'),
]
# The pages of others that reach deeper than the blocks (com.android.phone: *#*#4636#*#*, which has a switch for mobile data), and
# what Google's services tell the search of the settings about themselves
OTHERS = '''locked me.phh.treble.app/.TopLevelSettingsActivity
locked com.android.frameworks.core.batterystatsviewer/.BatteryConsumerPickerActivity
locked com.android.settings/.TestingSettingsBroadcastReceiver
locked com.android.phone/.settings.RadioInfo
locked com.android.phone/.settings.BandMode
no_gms com.google.android.gms/.app.search.GmsSearchIndexablesProvider
no_gms com.google.android.gms/.accountsettings.content.SettingsSearchContentProvider
no_gms com.google.android.settings.intelligence/.modules.search.askpixel.indexing.AskPixelIndexablesProvider
no_gms com.google.android.settings.intelligence/.modules.searchcontent.impl.SettingsIntelligenceSearchIndexProvider'''


def activities(tree):
    """(name, exported) of every activity in an "aapt2 dump xmltree" of a manifest"""
    out, inside = [], False
    for line in tree.splitlines():
        m = re.match(r'\s*E: ([\w-]+)', line)
        if m:
            inside = m.group(1) in ('activity', 'activity-alias')
            if inside:
                out.append({})
            continue
        m = re.search(r'android:(name|exported)\(0x\w+\)=(?:"([^"]*)"|(\S+))', line)
        if inside and m and m.group(1) not in out[-1]:
            out[-1][m.group(1)] = m.group(2) or m.group(3)
    return [(a.get('name', ''), a.get('exported') == 'true') for a in out]


def main():
    tree = subprocess.run([sys.argv[1], 'dump', 'xmltree', sys.argv[2], '--file', 'AndroidManifest.xml'], capture_output=True, check=True)
    count = {}
    for name, exported in activities(tree.stdout.decode('utf-8', 'replace')):
        if not exported:
            continue
        for block, what in RULES:
            if re.search(what, name):
                if block != '-':
                    print(block, PKG + '/' + name.replace(PKG, '', 1))
                    count[block] = count.get(block, 0) + 1
                break
    print(OTHERS)
    print('pages by block:', count, file=sys.stderr)
    # a Settings where these are not found is not the one this was written for
    few = [b for b, n in dict(no_wifi=8, no_hotspot=2, no_vpn=1, no_data=3, no_accounts=3, locked=3, no_apk=1).items() if count.get(b, 0) < n]
    if few:
        sys.exit('::error::too few pages found for: ' + ', '.join(few))


if __name__ == '__main__':
    main()
