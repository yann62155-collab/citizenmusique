#!/bin/bash
# Démarre un serveur puis un client avec des harpes posées, et prend des captures d'écran dans essai/.
mkdir -p run essai
F=run/world/datapacks/essai/data
mkdir -p $F/essai/function $F/minecraft/tags/function
echo '{"pack":{"pack_format":48,"description":"essai"}}' > run/world/datapacks/essai/pack.mcmeta
echo '{"values":["essai:tick"]}' > $F/minecraft/tags/function/tick.json
echo 'execute as @a if loaded 0 -60 0 unless block 0 -60 0 citizenmusique:harpe run function essai:pose' > $F/essai/function/tick.mcfunction
M='courant:{id:"dQw4w9WgXcQ",titre:"Essai",auteur:"Citizen",duree:213000,source:"YouTube"},position:-3500L,serie:1,volume:100,rayon:32'
{
  echo 'time set noon'; echo 'gamerule doDaylightCycle false'; echo 'gamerule doMobSpawning false'
  for h in "0 north true" "3 east false" "-3 west false" "6 south false"; do set -- $h
    [ $3 = true ] && N="{$M}" || N=
    echo "setblock $1 -60 0 citizenmusique:harpe[facing=$2,half=lower,joue=$3]$N strict" | sed 's/ strict//'
    echo "setblock $1 -59 0 citizenmusique:harpe[facing=$2,half=upper,joue=$3]"
  done
  echo 'give @a citizenmusique:harpe'
  echo 'tp @a 0.5 -60 -3.2 0 10'
} > $F/essai/function/pose.mcfunction
echo eula=true > run/eula.txt
printf 'level-type=minecraft\\:flat\ngamemode=creative\nonline-mode=false\nspawn-protection=0\n' > run/server.properties
printf 'onboardAccessibility:false\ntutorialStep:none\npauseOnLostFocus:false\nskipMultiplayerWarning:true\nguiScale:2\nrenderDistance:4\n' > run/options.txt

(timeout 420 ./gradlew runServer --no-daemon > essai/serveur.log 2>&1) &
for i in $(seq 80); do sleep 5; grep -qE 'Done \(|crash report|BUILD FAILED' essai/serveur.log && break; done
sleep 3; grep -E 'Done \(|crash report|BUILD FAILED' essai/serveur.log
pkill -INT -f 'nogui' ; sleep 12; pkill -KILL -f 'nogui'; sleep 2
mkdir -p run/saves && cp -r run/world run/saves/essai && rm -f run/saves/essai/session.lock

export ALSOFT_DRIVERS=null LIBGL_ALWAYS_SOFTWARE=1 DISPLAY=:99
Xvfb :99 -screen 0 1280x800x24 +extension GLX & sleep 2
(timeout 780 ./gradlew runEssai --no-daemon > essai/client.log 2>&1) &
for i in $(seq 120); do sleep 5; grep -qE 'Moteur audio (prêt|indisponible)|crash report|BUILD FAILED' essai/client.log && break; done
sleep 25; import -window root essai/1_harpe.png
sleep 20; import -window root essai/2_harpe.png
xdotool mousemove 640 400; W=$(xdotool search --name Minecraft | head -1); [ -n "$W" ] && xdotool windowfocus $W
xdotool click 3; sleep 6; import -window root essai/3_pupitre.png
xdotool type --delay 60 'greensleeves harpe'; sleep 1; xdotool key Return; sleep 9; import -window root essai/4_recherche.png
echo '=== client'; grep -iE 'citizenmusique|citizen musique|crash|Exception|Dev joined|sound' essai/client.log | head -60
mogrify -crop 854x480+213+160 +repage essai/*.png; montage essai/*.png -tile 2x2 -geometry 854x480+2+2 -quality 78 essai/planche.jpg; echo IMG_DEBUT; base64 -w 4000 essai/planche.jpg; echo IMG_FIN
cp -r run/crash-reports essai/ 2>/dev/null; pkill -KILL java; true
