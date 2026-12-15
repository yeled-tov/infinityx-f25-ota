# Fix the vendor gain tables for this kernel's mt6358 codec driver.
# 1. mic preamp control names: Audio_PGA1/2_Setting (old MTK driver) -> "PGA1 Volume"/"PGA2 Volume"
# 2. the driver allows 0..24 dB, the tables ask for up to 30 dB: cap ul_pga_gain_map at MAXPGA and lower
#    swagc_gain_map (digital attenuation, total = pga - swagc) by the same amount, so the total gain stays.
# 3. with HS=1, the earpiece amplifier: Handset_PGA_GAIN -> "Handset Volume". The HAL writes the position in
#    voice_buffer_gain_string (0 = +8 dB ... 18 = -10 dB), which is exactly the driver's register code.
# Works per <ParamUnit>: buffers its lines, fixes them at </ParamUnit>.
function flush(   i, pv, sv, n, m, k, d, out) {
    if (pi && si) {
        n = split(val(buf[pi]), pv, ",")
        m = split(val(buf[si]), sv, ",")
        if (n == m) {
            for (k = 1; k <= n; k++) {
                d = pv[k] - MAXPGA
                if (d > 0) { pv[k] = MAXPGA; sv[k] = sv[k] - d }
            }
            buf[pi] = setval(buf[pi], pv, n)
            buf[si] = setval(buf[si], sv, m)
        }
    }
    for (i = 1; i <= nb; i++) print buf[i]
    nb = 0; pi = 0; si = 0
}
function val(line,   v) { v = line; sub(/.*value="/, "", v); sub(/".*/, "", v); return v }
function setval(line, a, n,   k, s, pre, post) {
    s = a[1]; for (k = 2; k <= n; k++) s = s "," a[k]
    pre = line; sub(/value=".*/, "", pre)
    post = line; sub(/.*value="[^"]*"/, "", post)
    return pre "value=\"" s "\"" post
}
{
    gsub(/"Audio_PGA1_Setting"/, "\"PGA1 Volume\"")
    gsub(/"Audio_PGA2_Setting"/, "\"PGA2 Volume\"")
    if (HS) gsub(/"Handset_PGA_GAIN"/, "\"Handset Volume\"")
}
/<ParamUnit param_id=/ { inu = 1; nb = 0; pi = 0; si = 0 }
inu {
    buf[++nb] = $0
    if ($0 ~ /name="ul_pga_gain_map"/) pi = nb
    if ($0 ~ /name="swagc_gain_map"/) si = nb
    if ($0 ~ /<\/ParamUnit>/) { inu = 0; flush() }
    next
}
{ print }
