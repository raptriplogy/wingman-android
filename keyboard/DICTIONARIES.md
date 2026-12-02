# Keyboard dictionaries (keyboard/src/main/assets/dicts)

From HeliBoard's dictionary repository, https://codeberg.org/Helium314/aosp-dictionaries (see its README for sources):

| File | Language | Licence / source |
|---|---|---|
| main_en-US.dict, main_en-GB.dict | English | AOSP word lists |
| main_bn.dict | Bengali (বাংলা) | Bangla dictionary by Md. Rifat Hasan Jihan, source lists under CC BY 4.0 |
| main_hi.dict | Hindi (हिंदी) | AOSP word list, GPLv2 |
| main_hi_zz.dict | Hinglish (Hindi in English letters) | Hinglish word list from the repository above (wordlists/main_hi_ZZ.source) |

Made for Wingman:

| File | Language | How it was made |
|---|---|---|
| main_bn_zz.dict | Banglish (Bengali in English letters) | Everyday Banglish chat words written by Wingman's AI; the 3,000 most common words of main_bn (CC BY 4.0, Md. Rifat Hasan Jihan) in their usual Roman spelling, keeping their frequencies; and the 6,000 most common words of the AOSP English (US) list. Compiled with dicttool_aosp.jar from the same repository. |

Hinglish and Banglish are "secondary locales" of the English keyboard (wingman/WingmanLanguages.kt), so their words come up while typing in English.
