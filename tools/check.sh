#!/bin/bash
# check.sh V4|V5: make the recipe and prove the Java builder gives FirmwareKit's device
cd /home/claude/app; if [ $1 = V4 ]; then D=../fw/dev A=../fw/nand.pre B=../fw/nand.post I=../fw/fw.ipsw R=assets/recipe.bin T=../fw/test; else D=../fw5/devc A=../fw5/nandA3 B=../fw5/nandB3 I=../fw5/fw.ipsw R=assets/recipe5.bin T=../fw5/test; fi
[ -n "$2" ] && R=$2; mkdir -p $T/nand; javac -nowarn -d out/t src/com/techguru/ios4droid/{Builder,Ios}.java tools/*.java 2>&1 | grep -E "error|\^" ; J="java -Xmx5g -cp out/t com.techguru.ios4droid"
$J.MakeRecipe $1 $D $A $B $I $R 2>&1 | grep -v Picked; rm -f $T/nand/bus?-ce?.pages
java -Xmx256m -cp out/t com.techguru.ios4droid.Check $1 $I $R $T /tmp/work 2>&1 | grep -v Picked; for f in bus{0,1}-ce{0,1,2,3}.pages geometry.json; do cmp $B/$f $T/nand/$f && echo -n "same "; done; cmp $D/kboot.bin $T/kboot.bin && echo kboot same
