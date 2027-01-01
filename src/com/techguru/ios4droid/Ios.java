package com.techguru.ios4droid;

import java.io.File;

/** The iOS versions the app runs. Each has its own folders, so one's data never touches the other's. */
public enum Ios {
    V4("4.0", "8A293", "recipe.bin", "", 4000,
        "018-6303-385.dmg", "8b2915719d9f90ba5521faad1eadbb3d942991bd55e5a0709f26e9db3931517e054afa50",
        new String[] { "8e4c493706b43f9fd92021126bebfeda", "f241daee7e32a7caf99d55fa0ab17e41501d03d69fe2e02b57688d0b1781e659" },
        new String[] { "3fbb3880298f43dfb7d1bd258b58163d", "713f68ac63cc25ab91d8d1eab951b2d32dd3e7a4be3a9cab13f2d71c7017225e" },
        "applelogo-640x960.s5l8930x.img3", new String[] { "eab39b46e705b57f820beeea28ea051e", "0feb8e5306e2a529e4f7b39e24fc49e90669c15c218d29c55ac734f7516c5519" },
        "24608", "246080000000001"),
    V5("5.0", "9A334", "recipe5.bin", "5", 4000,
        "018-7879-364.dmg", "5e5c52fd7e439936d89659b5aa4f79206cd64f09c9961e9d4712a0131075966e2271b354",
        new String[] { "346388f77ae9f059f9dc9ccc18efbe4a", "9c548f25fee9aa4a625adbb3786ddfadb1c0466897507f713d8bb3edbe960d58" },
        new String[] { "405679c2f3366b32cce54faf77651611", "0c1e3e471b1cf6633c992f556f93257e6e2c295af77da52522c93b19a3b03f2a" },
        "applelogo-640x960.s5l8930x.img3", new String[] { "e65ce8671b58fc4c779e166eab10e8ff", "9d4f781b6384b85b8b5a6cc0b33bc584163b546fca3defff21137d7dcc50d380" },
        "310410", "310410000000001"),   // from iOS 5 on, Setup takes its first language from the network's country
    V6("6.0", "10A403", "recipe6.bin", "6", 4300,
        "038-6494-001.dmg", "ca9ed452f256fa47ccdb387fdc0daa53d19428b2569fb089af58df576f6e54a4fb6de0ae",
        new String[] { "1190191032be38e772b988e3ad92d1c2", "9ab5b2651cc8b63ba0d5c05f0218cdbbb1ca24af78853bed97e36412c989a770" },
        new String[] { "d75584bbdd07b5fe5dcbc85b3a62f13d", "bd4b014f7663215a2d31117b9072019d9f723a2f817eebf10f2fce89d9852e0b" },
        "applelogo@2x.s5l8930x.img3", new String[] { "a14d007b10b063d75aae4a2b91999e6c", "25705802dd917d9c651c9b8c49cc4d8874c3a67f5ce1a0adfd4758a14ddff454" },
        "310410", "310410000000001"),
    V7("7.0", "11A465", "recipe7.bin", "7", 5000,
        "038-3447-395.dmg", "89d4dadced94577508999a1ce2a08b346328d9b25ad4e63b4220ce441cce35cf9e0a108b",
        new String[] { "080e73887ad47a8ef671d69a20328482", "38743f053530c6e9fb1a09e812c401d557ea74100c729e9224663b1091765bcb" },
        new String[] { "e192230b85dd41e6f2c38c725bce55bb", "27e9fb09aa1af2f3e690a74d6e077980f66e498a38f03b6e1383d845c73d8ece" },
        "applelogo@2x~iphone.s5l8930x.img3", new String[] { "d4ca7e1f04987ad8aba504aebc6c322f", "0f784be074c3655e3fdf62aa35a404cfea2b99c07e4262769256c00c1290b812" },
        "310410", "310410000000001");

    /** "4.0", its build, its recipe in assets, what its folders end in, and the free megabytes its setup needs. */
    final String name, build, recipe, suffix;
    final int mb;
    // Published firmware keys (theapplewiki.com, iPhone3,1): the root file system, then { IV, key } of the others.
    final String root, rootKey, logoFile;
    final String[] kernel, tree, logo;
    /** The network the phone is on: MCC and MNC, and the SIM's number. */
    final String mccMnc, imsi;

    Ios(String name, String build, String recipe, String suffix, int mb, String root, String rootKey, String[] kernel, String[] tree, String logoFile, String[] logo, String mccMnc, String imsi) {
        this.name = name; this.build = build; this.recipe = recipe; this.suffix = suffix; this.mb = mb;
        this.root = root; this.rootKey = rootKey; this.kernel = kernel; this.tree = tree; this.logoFile = logoFile; this.logo = logo;
        this.mccMnc = mccMnc; this.imsi = imsi;
    }
    /** The system as the IPSW gives it, and what the phone has written since. 4.0's are where the first versions had them. */
    File device(File files) { return new File(files, "device" + suffix); }
    File state(File files) { return new File(files, "state" + suffix); }
    boolean ready(File files) { return new File(device(files), "ready").exists(); }
}
