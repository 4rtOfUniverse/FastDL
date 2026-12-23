# FastDL setup
1. Public GitHub repo banao, zip ke andar ki sab files (.github folder bhi) main branch par daalo.
2. Key ek baar banao (PC ya Termux):
   keytool -genkeypair -keystore release.jks -alias app -keyalg RSA -validity 10000
   base64 -w0 release.jks
3. Settings > Secrets and variables > Actions: KEYSTORE_B64 (base64 output), KS_PASS (password).
4. Actions tab me build chalao; APK Releases me milega. Key ka backup rakho.
