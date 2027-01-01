set -e; export PATH=/home/claude/android/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin:/home/claude/android/xb:$PATH; P=/home/claude/android/prefix; cd /home/claude/android/src
AC="--host=aarch64-linux-android --prefix=$P --disable-shared --enable-static CC=/home/claude/android/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang AR=/home/claude/android/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ar RANLIB=/home/claude/android/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-ranlib STRIP=/home/claude/android/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
export CFLAGS="-O2 -fPIC -I$P/include" LDFLAGS="-L$P/lib"
(cd libffi-3.4.6 && ./configure $AC --disable-docs && make -j3 install)
(cd pcre2-10.42 && ./configure $AC --disable-pcre2grep-callout && make -j3 install)
(cd nettle-3.9.1 && ./configure $AC --disable-public-key --disable-documentation --disable-openssl --disable-assembler && make -j3 libnettle.a nettle.pc && make install-headers install-static install-pkgconfig)
unset CFLAGS LDFLAGS
(cd openssl-3.0.13 && ANDROID_NDK_ROOT=/home/claude/android/android-ndk-r28c ./Configure android-arm64 -D__ANDROID_API__=29 no-shared no-tests no-engine no-ui-console --prefix=$P --libdir=lib && make -j3 build_libs && cp libcrypto.a $P/lib/ && cp -r include/openssl $P/include/)
(cd device-tree-compiler-1.7.0/libfdt && make -C .. version_gen.h; /home/claude/android/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang -O2 -fPIC -c fdt*.c -I. && llvm-ar rcs $P/lib/libfdt.a fdt*.o && cp fdt.h libfdt.h libfdt_env.h $P/include/)
printf 'prefix=%s\nName: libfdt\nDescription: x\nVersion: 1.7.0\nLibs: -L${prefix}/lib -lfdt\nCflags: -I${prefix}/include\n' $P > $P/lib/pkgconfig/libfdt.pc
M="--cross-file /home/claude/android/cross.txt --prefix $P --libdir lib --default-library static --buildtype release"
(cd glib-2.80.0 && meson setup b $M -Dtests=false -Dglib_debug=disabled -Dselinux=disabled -Dlibmount=disabled -Dintrospection=disabled -Dman-pages=disabled --wrap-mode nodownload --force-fallback-for=intl && ninja -C b install)
(cd pixman-0.42.2 && meson setup b $M -Dtests=disabled -Dgtk=disabled -Dlibpng=disabled -Dopenmp=disabled -Da64-neon=disabled && ninja -C b install)
(cd libslirp-*/ && meson setup b $M && ninja -C b install)
echo DEPS OK
