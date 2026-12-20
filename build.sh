#!/bin/sh
set -e
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes lib/api
python - <<'P'
import zipfile
z = zipfile.ZipFile('lib/FlameCord.jar')
for n in z.namelist():
    if n.startswith('META-INF/libraries/') and n.endswith('.jar'):
        open('lib/api/' + n.split('/')[-1], 'wb').write(z.read(n))
P
CP=$(ls lib/api/*.jar | tr '\n' "${CP_SEP:-:}")
javac --release 21 -encoding UTF-8 -cp "$CP" -d build/classes src/fr/clovergames/proxy/*.java
java -cp "build/classes${CP_SEP:-:}resources${CP_SEP:-:}$CP" fr.clovergames.proxy.CloverProxyCheck
rm build/classes/fr/clovergames/proxy/CloverProxyCheck.class
jar --create --file build/CloverProxy.jar -C build/classes fr -C resources bungee.yml -C resources config.yml
echo build/CloverProxy.jar
