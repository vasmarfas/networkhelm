# MIB dictionary

`build.py` writes `core/schema/snmp-mibs.tsv`. The SNMP session uses this dictionary to name what an agent has, to show its values and to know what can be written. Gradle turns the file into Kotlin (`bundleMibs` in `core/build.gradle.kts`), so after you rebuild the file nothing else needs to change.

The modules come from two sources:

- RFC texts, `https://www.rfc-editor.org/rfc/rfcNNNN.txt`, for RFC 1213, 1573 (only the 1994 IANAifType-MIB), 2578, 2579, 2790, 2863, 3411, 3412, 3413, 3414, 3415, 3418, 3433, 3584, 3621, 3635, 4001, 4022, 4113, 4188, 4292, 4293, 4363 and 6933. Save them under their own names (`rfc2863.txt`) in one folder.
- net-snmp 5.9 MIB files (`/usr/share/snmp/mibs`, the `libsnmp-base` package on Debian and Ubuntu): NET-SNMP-*, UCD-* and LM-SENSORS-MIB.

The script needs Python 3.8 or newer and no packages:

```
python tools/snmp-mibs/build.py <folder of RFC texts> <folder of net-snmp MIBs>
```

It reads every `.txt` file in the given folders and stops with a list of names if a module is missing. It cuts the modules out of the RFC pages and parses OBJECT-TYPE, OBJECT IDENTIFIER, OBJECT-IDENTITY, MODULE-IDENTITY and TEXTUAL-CONVENTION. Then it writes one line per object, sorted by OID, with these columns:

- OID, name, module
- kind: `group`, `scalar`, `table`, `entry`, `column` or `vendor`
- base type, textual convention, display hint, enumeration, access
- INDEX of an entry: `*` marks IMPLIED, and AUGMENTS is resolved to the index of the entry it extends
- units

Descriptions stay out. The `vendor` lines are the IANA enterprise numbers of common vendors, kept by hand in `VENDORS`. Three textual conventions come from modules the script does not read (HCNUM-TC, RMON2-MIB, IANA-RTPROTO-MIB), so `OUTSIDE` gives them by their base type.

I compared the OIDs, access, indexes and enumerations of the result with `snmptranslate -Td` of net-snmp 5.9.4 over the same modules. They differ only where net-snmp shows the older RFC1213-MIB text of an object that a newer module redefines.
