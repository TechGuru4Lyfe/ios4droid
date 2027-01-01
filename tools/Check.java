package com.techguru.ios4droid;
import java.io.*;
public class Check { public static void main(String[] a) throws Exception { Ios v = Ios.valueOf(a[0]); a = java.util.Arrays.copyOfRange(a, 1, a.length); long t = System.currentTimeMillis(); new File(a[3]).mkdirs(); int[] l = { -1 };
  Builder.build(new File(a[0]), v, new FileInputStream(a[1]), new File(a[2]), new File(a[3]), p -> { if (p / 20 != l[0]) { l[0] = p / 20; System.out.print(p + "% "); } }); System.out.println((System.currentTimeMillis() - t) / 1000 + " s"); } }
