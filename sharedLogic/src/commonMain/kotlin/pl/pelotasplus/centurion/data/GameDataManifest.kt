package pl.pelotasplus.centurion.data

data class DataFileSpec(val name: String, val size: Int, val sha256: String)

/** Pinned files of the GOG "Centurion: Defender of Rome" release. */
object GameDataManifest {
    val required: List<DataFileSpec> = listOf(
        DataFileSpec("CENT.DAT", 14770, "f9de077ec44057f9bee6a296222e67874840504f9fdc56d0a2449fbcc4e3e981"),
        DataFileSpec("CENT.DIR", 240, "89fe33b53b9d2ca038193f8af54663db9c1f8fbc127eb460f12e3b87301702c3"),
        DataFileSpec("MINIT.DAT", 41349, "a0ccb40ee683ef6432804763574b6d82fda72b5f536ffd1d23ce6fb4315d84cf"),
        DataFileSpec("MINIT.DIR", 140, "8d3ac4dca0443bfadafc1d5f1df6bd19b6d54a28137b4df367d79cbe645c0d89"),
        DataFileSpec("MMAP.DAT", 23516, "c62a6650ca2edccec77c3f94733cc0e6e9bc252a54da42e05eb2c1e40d7e79e9"),
        DataFileSpec("MMAP.DIR", 40, "c8eca1552af49b8b96a71a46be66d1f46513ef21f11d7efcf55e55e867aa78b4"),
        DataFileSpec("BATL.DAT", 96479, "a62aaf8e54ed446127a4f5f81bdedbbe6ec2411bedbe8877e79247f129d6c011"),
        DataFileSpec("BATL.DIR", 440, "eaa2ec6eee41322cdadecdd1f6ab7a6d34ca603e538cc0a9aced75949a45a9fa"),
        DataFileSpec("MGLAD.DAT", 72758, "12e42ae63b6a97f3c5bd55be6de93ee97c13864d7d280a66f8539e5caeb7f688"),
        DataFileSpec("MGLAD.DIR", 480, "53a1cbf8888378f87bc8205a3f3ba8605f34eba5cd876591202966f8b925c685"),
        DataFileSpec("MNAVAL.DAT", 34713, "d1e024645d622c27e40d76dab2b5d5626792a0b7322eaf6d9551ff522ccc0be9"),
        DataFileSpec("MNAVAL.DIR", 500, "86e8fbc83a7c328350d8703ef0ed5060b9b69decf1ec147c20e46a270576ce9d"),
        DataFileSpec("MRACE.DAT", 49309, "412ab054269be644d297949ab9619b2b9a932b52d5724e2c283a0d0fecfab733"),
        DataFileSpec("MRACE.DIR", 280, "39aa3095a8dc4ac429fb42123f2509bbe40dfc8a3ff67d76aa1a4a61659367d6"),
        DataFileSpec("NAVL.DAT", 34705, "6bb4b5888ab2de8c25b9c748e85a9f27b8a137e8a58b02b026ecdc0e2bfffea3"),
        DataFileSpec("NAVL.DIR", 100, "130978652377097fbe981752ceead4c18fef0d295798aaff33eeaeba419d97dc"),
        DataFileSpec("MNEGO.DAT", 196775, "b0d09e6e9c477a08b58d679d4e4aedb2250f5418c29d35f3ae43c22cf49c3679"),
        DataFileSpec("MNEGO.DIR", 2040, "e0733061074389d5098240cfb27cc41d1d12f046c3908de294295e1d7c9f59b4"),
        DataFileSpec("OVL0.OVL", 96272, "0bf9886ced8b189a024605d1a81cee232cad19a3bcead0f34026e445cd3dbf1a"),
    )
    val optionalSaves: List<String> = listOf("0.CSV", "1.CSV", "2.CSV")
}
