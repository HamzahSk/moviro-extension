# Synchrony pada CloudStream

`src/main/resources/com/moviro/lib/synchrony/synchrony-v2.4.5.1.js` menyimpan
sumber upstream. `synchrony-v2.4.5.1.rhino.js` adalah hasil Babel standalone
7.26.9, preset `env`, target IE 11, `modules: false`, `sourceType: script`,
`comments: false`, `compact: true`. Sebelum transformasi, export terakhir
`export{X as Deobfuscator,Y as Transformer};` diganti menjadi
`var Deobfuscator=X, Transformer=Y;`.

Aset hasil transformasi membuat syntax modern dapat diparsing Rhino 1.7.14 yang
sudah tersedia. Build Gradle tidak membutuhkan Node/npm atau dependency native
QuickJS. Keduanya dikemas sebagai resource library. Tes `DeobfuscatorTest`
memuat aset yang sama dan memastikan constant folding berjalan.
