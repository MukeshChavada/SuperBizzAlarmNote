# Store Publishing Guide — Superbizz Alarm Note

Both apps are **100% independent, offline-first, and English-only**, with a **Free Download + 14-Day Pro Trial (5 tasks free afterward) -> $2.00/year** store subscription/add-on and **zero serial numbers**.

---

## 1. Android — Google Play Store (`superbizz-alarm-note-android`)

1. **Create a Google Play Console Account** ($25 one-time).
2. **Generate a Release Keystore & Signed AAB:**
   - Open `C:\Users\CM\.gemini\antigravity\scratch\superbizz-alarm-note-android` in Android Studio.
   - `Build -> Generate Signed Bundle / APK -> Android App Bundle (.aab)`.
3. **Configure the $2.00/year Subscription:**
   - In Play Console -> **Monetize -> Subscriptions**, create Product ID:
     `superbizz_pro_yearly`
   - Add a Yearly Base Plan priced at **$2.00 USD / year** (auto-converted globally).
4. **App Content Declarations:**
   - Exact Alarm (`SCHEDULE_EXACT_ALARM`) & Full-Screen Intent (`USE_FULL_SCREEN_INTENT`): declare as an alarm/schedule reminder app.
   - Add a Privacy Policy URL stating that all schedules, notes, and logs are stored locally on the user's device.
5. **Closed Testing (New Personal Accounts):**
   - Invite 12+ testers to opt in for 14 continuous days before requesting Production access.

---

## 2. Windows — Microsoft Store (`superbizz-alarm-note-windows`)

1. **Create a Microsoft Partner Center Account** and reserve app name **`Superbizz Alarm Note`**.
2. **Create Store Add-on ($2.00/year):**
   - In Partner Center -> **Add-ons**, create a Durable/Subscription Add-on with Offer Token:
     `superbizz_pro_yearly`
   - Price it at **$2.00 USD / year**.
3. **Update `Packaging/Package.appxmanifest`:**
   - Replace `Name`, `Publisher`, and `PublisherDisplayName` with the exact values from **Partner Center -> Product Identity**.
   - Provide Store logo PNGs in `Assets\` (`44x44`, `150x150`, `StoreLogo 50x50`).
4. **Build MSIX Package:**
   - Publish self-contained or framework-dependent output (`dotnet publish -c Release -r win-x64`) and package with `MakeAppx.exe` (or open the solution in Visual Studio with a **Windows Application Packaging Project** referencing `SuperbizzAlarmNote.App`) to produce `.msixupload`.
   - Microsoft Store signs the uploaded package automatically (no separate paid EV certificate required for Store distribution).
