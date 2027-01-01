#!/bin/bash
# check.sh V4..V7: make the recipe and prove the Java builder gives FirmwareKit's device
cd /home/claude/app; n=${1#V}; d=dev; [ $n = 4 ] && n=; [ "$n" = 5 ] && d=devc
D=../fw$n/$d A=../fw$n/nandA B=../fw$n/nandB I=../fw$n/fw.ipsw R=assets/recipe$n.bin T=../fw$n/test
[ -n "$2" ] && R=$2; mkdir -p $T/nand; javac -nowarn -d out/t src/com/techguru/ios4droid/{Builder,Ios}.java tools/*.java 2>&1 | grep -E "error|\^" ; J="java -Xmx5g -cp out/t com.techguru.ios4droid"
$J.MakeRecipe $1 $D $A $B $I $R 2>&1 | grep -v Picked; rm -f $T/nand/bus?-ce?.pages
java -Xmx256m -cp out/t com.techguru.ios4droid.Check $1 $I $R $T /tmp/work 2>&1 | grep -v Picked; for f in bus{0,1}-ce{0,1,2,3}.pages geometry.json; do cmp $B/$f $T/nand/$f && echo -n "same "; done; cmp $D/kboot.bin $T/kboot.bin && echo kboot same
