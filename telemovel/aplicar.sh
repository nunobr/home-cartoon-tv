#!/usr/bin/env bash
# Transforma a app Jellyfin Android (em $1) na app "Home Cartoon".
set -euo pipefail
UP="$1"
AQUI="$(cd "$(dirname "$0")" && pwd)"
RES="$UP/app/src/main/res"

# Imagens
rm -f "$RES/drawable/ic_launcher_foreground.xml" "$RES/drawable/ic_splash.xml" "$RES/drawable/app_logo.xml"
cp -r "$AQUI/res/." "$RES/"

# Nome
sed -i 's#<string name="app_name" translatable="false">Jellyfin</string>#<string name="app_name" translatable="false">Home Cartoon</string>#' "$RES/values/strings_donottranslate.xml"
sed -i 's#<string name="app_name_short" translatable="false">Jellyfin</string>#<string name="app_name_short" translatable="false">Home Cartoon</string>#' "$RES/values/strings_donottranslate.xml"
grep -q '>Home Cartoon</string>' "$RES/values/strings_donottranslate.xml"

# Cor de fundo do ícone
sed -i 's#<color name="ic_launcher_background">[^<]*</color>#<color name="ic_launcher_background">\#FFFFFF</color>#' "$RES/values/colors.xml"

# Identificador próprio (instala-se ao lado do Jellyfin) e nome do ficheiro
sed -i 's#^\(\s*\)minSdk = #\1applicationId = "pt.homecartoon.mobile"\n\1minSdk = #' "$UP/app/build.gradle.kts"
grep -q 'applicationId = "pt.homecartoon.mobile"' "$UP/app/build.gradle.kts"
sed -i 's#jellyfin-android-v#home-cartoon-telemovel-v#' "$UP/app/build.gradle.kts"
echo "Home Cartoon aplicado."

# Atualizador automático (aviso ao abrir + botão nas Definições)
python3 - "$UP" "$AQUI/../partilhado" <<'PY'
import sys, os, shutil
up, shared = sys.argv[1], sys.argv[2]
main = os.path.join(up, 'app/src/main')
pkg_dir = os.path.join(main, 'java/org/jellyfin/mobile/homecartoon')
os.makedirs(pkg_dir, exist_ok=True)
src = open(os.path.join(shared, 'HomeCartoonUpdater.kt')).read().replace('__PKG__', 'org.jellyfin.mobile')
open(os.path.join(pkg_dir, 'HomeCartoonUpdater.kt'), 'w').write(src)
open(os.path.join(pkg_dir, 'HomeCartoonUrls.kt'), 'w').write(
    'package org.jellyfin.mobile.homecartoon\n\nconst val HOME_CARTOON_VERSION_URL = '
    '"https://github.com/nunobr/home-cartoon-tv/releases/download/telemovel/home-cartoon-telemovel.json"\n')
os.makedirs(os.path.join(main, 'res/xml'), exist_ok=True)
shutil.copy(os.path.join(shared, 'hc_update_paths.xml'), os.path.join(main, 'res/xml/hc_update_paths.xml'))

mf = os.path.join(main, 'AndroidManifest.xml'); m = open(mf).read()
perm = '<uses-permission android:name="android.permission.INTERNET" />'
assert perm in m, 'INTERNET permission not found'
m = m.replace(perm, perm + '\n    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />', 1)
prov = '''        <provider
            android:name=".homecartoon.HomeCartoonFileProvider"
            android:authorities="${applicationId}.hcupdate"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/hc_update_paths" />
        </provider>
    </application>'''
assert m.count('</application>') == 1
m = m.replace('    </application>', prov) if '    </application>' in m else m.replace('</application>', prov)
open(mf, 'w').write(m)

ma = os.path.join(main, 'java/org/jellyfin/mobile/MainActivity.kt'); s = open(ma).read()
anchor = '        setContentView(R.layout.activity_main)\n'
assert anchor in s, 'MainActivity anchor not found'
s = s.replace(anchor, anchor + '        org.jellyfin.mobile.homecartoon.HomeCartoonUpdater.checkOnStart(this, org.jellyfin.mobile.homecartoon.HOME_CARTOON_VERSION_URL)\n', 1)
open(ma, 'w').write(s)

sf = os.path.join(main, 'java/org/jellyfin/mobile/settings/SettingsFragment.kt'); s = open(sf).read()
anchor = '    private fun buildSettingsScreen() = screen(requireContext()) {\n'
assert anchor in s, 'SettingsFragment anchor not found'
pref = '''        pref("hc_update") {
            title = "Procurar atualizações"
            summary = "Ver se há uma versão nova da Home Cartoon"
            defaultOnClick {
                org.jellyfin.mobile.homecartoon.HomeCartoonUpdater.check(
                    requireActivity(),
                    org.jellyfin.mobile.homecartoon.HOME_CARTOON_VERSION_URL,
                    silent = false,
                )
            }
        }
'''
s = s.replace(anchor, anchor + pref, 1)
open(sf, 'w').write(s)
print('Atualizador aplicado.')
PY

# Textos: "Jellyfin" -> "Home Cartoon" em todos os idiomas (endereços como jellyfin.org ficam iguais)
python3 - "$RES" <<'PY'
import sys, glob, re
n = 0
for f in glob.glob(sys.argv[1] + '/values*/strings*.xml'):
    s = open(f, encoding='utf-8').read()
    s2 = re.sub(r'(?<![\w./])Jellyfin(?!\w|\.\w)', 'Home Cartoon', s)
    if s2 != s:
        open(f, 'w', encoding='utf-8').write(s2); n += 1
print(f'Textos alterados em {n} ficheiros.')
PY
