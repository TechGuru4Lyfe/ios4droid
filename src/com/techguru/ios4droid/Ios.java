package com.techguru.ios4droid;

import java.io.File;

/** The iOS versions the app runs. Each has its own folders, so one's data never touches the other's. */
public enum Ios {
    V4("4.0", "8A293", "recipe.bin", "",
        "018-6303-385.dmg", "8b2915719d9f90ba5521faad1eadbb3d942991bd55e5a0709f26e9db3931517e054afa50",
        new String[] { "8e4c493706b43f9fd92021126bebfeda", "f241daee7e32a7caf99d55fa0ab17e41501d03d69fe2e02b57688d0b1781e659" },
        new String[] { "3fbb3880298f43dfb7d1bd258b58163d", "713f68ac63cc25ab91d8d1eab951b2d32dd3e7a4be3a9cab13f2d71c7017225e" },
        new String[] { "eab39b46e705b57f820beeea28ea051e", "0feb8e5306e2a529e4f7b39e24fc49e90669c15c218d29c55ac734f7516c5519" },
        "24608", "246080000000001"),
    V5("5.0", "9A334", "recipe5.bin", "5",
        "018-7879-364.dmg", "5e5c52fd7e439936d89659b5aa4f79206cd64f09c9961e9d4712a0131075966e2271b354",
        new String[] { "346388f77ae9f059f9dc9ccc18efbe4a", "9c548f25fee9aa4a625adbb3786ddfadb1c0466897507f713d8bb3edbe960d58" },
        new String[] { "405679c2f3366b32cce54faf77651611", "0c1e3e471b1cf6633c992f556f93257e6e2c295af77da52522c93b19a3b03f2a" },
        new String[] { "e65ce8671b58fc4c779e166eab10e8ff", "9d4f781b6384b85b8b5a6cc0b33bc584163b546fca3defff21137d7dcc50d380" },
        "310410", "310410000000001");   // iOS 5's Setup takes its first language from the network's country

    /** "4.0", its build, its recipe in assets, and what its folders end in. */
    final String name, build, recipe, suffix;
    // Published firmware keys (theapplewiki.com, iPhone3,1): the root file system, then { IV, key } of the others.
    final String root, rootKey;
    final String[] kernel, tree, logo;
    /** The network the phone is on: MCC and MNC, and the SIM's number. */
    final String mccMnc, imsi;

    Ios(String name, String build, String recipe, String suffix, String root, String rootKey, String[] kernel, String[] tree, String[] logo, String mccMnc, String imsi) {
        this.name = name; this.build = build; this.recipe = recipe; this.suffix = suffix;
        this.root = root; this.rootKey = rootKey; this.kernel = kernel; this.tree = tree; this.logo = logo;
        this.mccMnc = mccMnc; this.imsi = imsi;
    }
    /** The system as the IPSW gives it, and what the phone has written since. 4.0's are where the first versions had them. */
    File device(File files) { return new File(files, "device" + suffix); }
    File state(File files) { return new File(files, "state" + suffix); }
    boolean ready(File files) { return new File(device(files), "ready").exists(); }
}
