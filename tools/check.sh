#!/bin/bash
# check.sh: make the recipe and prove the Java builder gives FirmwareKit's device
cd /home/claude/app; javac -nowarn -d out/t src/com/techguru/ios4droid/Builder.java tools/*.java 2>&1 | grep -E "error|\^" ; J="java -Xmx3g -cp out/t com.techguru.ios4droid"
$J.MakeRecipe ../fw/dev ../fw/nand.pre ../fw/nand.post ../fw/fw.ipsw assets/recipe.bin 2>&1 | grep -v Picked; rm -f /home/claude/fw/test/nand/*.pages
java -Xmx256m -cp out/t com.techguru.ios4droid.Check ../fw/fw.ipsw assets/recipe.bin ../fw/test /tmp/work 2>&1 | grep -v Picked; for f in nand.post/bus{0,1}-ce{0,1,2,3}.pages nand.post/geometry.json; do cmp ../fw/$f ../fw/test/nand/$(basename $f) && echo -n "same "; done; cmp ../fw/dev/kboot.bin ../fw/test/kboot.bin && echo kboot same
