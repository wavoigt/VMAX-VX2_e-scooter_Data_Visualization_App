# VMAX Live (Android Studio Project)

Records riding mode, speed, power, temperature, and battery level of the VMAX VX2 Pro live as graphs via Bluetooth LE and exports them as CSV files to `Downloads/VMax VX2 Pro/`.
Requires Android 12 or higher (`minSdk 31`).

Coded with support of Claude Sonnet 5.5

<img width="200" height="385" alt="VMAX Live Screenshot200" src="https://github.com/user-attachments/assets/74403184-7b10-4380-b63d-9f2273446a81" />
<img width="200" height="385" alt="VMAX Live Screenshot200-2" src="https://github.com/user-attachments/assets/9c56e888-6f4f-4256-9d34-6623bcd40a01" />
<img width="200" height="385" alt="VMAX Live Screenshot200-3" src="https://github.com/user-attachments/assets/815e30c2-d2f6-43e5-beed-35c6d0361d3d" />

## Compatibility
* Tested on my **VMAX VX2 Pro** — I assume the app works with all VX variants equipped with the **Zydtech/Hobbywing** controller.
* I am not sure whether this version works with the **VX2 Extreme / VX4 (LT / ST / GT)**.
* The app will likely **not** work on newer models such as the **New VX2 HUB** or **New VX2 Gear**, as they use a **V-Core** controller.
> **Note:** Please check the **Configuration** section below before connecting for the first time.

## Installing the APK on Android (12+)
1. Open the **Releases** page of this repository on your smartphone and download the `.apk` file.
2. Open the downloaded file via your browser's download notification or the **Files / Downloads** app.
3. Phone: If prompted, tap **Settings** and enable **Allow from this source** for your browser or file manager, then go back and tap **Install**.
4. Open **VMAX Live** from your app drawer and allow Bluetooth / nearby devices permissions when pressing **Start** for the first time.

## Configuration
**Data Folder** (Select Once)\
On first launch, the Live View displays a prompt with "Select Folder" (also available under "Settings").
Select, for example, `Download/VMax VX2 Pro` there (using "Create new folder" if needed).\
CSV files, raw data, and config.ini will then be stored in this folder, and access will persist even after reinstalling the app or switching the signing key (Debug -> signed).

**Before connecting for the first time, you need to configure your e-scooter's controller address:**
1. Turn on your e-scooter, open the official **VMAX connect** app, and tap **ReScan** if necessary.
2. An identifier starting with e.g. `HW...` will appear, along with a 12-character MAC address directly below it.
3. Note down both lines, completely close the official VMAX app, and open **VMAX Live**.
4. Go to **Settings**, enter the identifier under **Bluetooth Name**, and enter the 12-character address under **Bluetooth Address**.
5. Switch off Demo Mode

## Language
The app is bilingual (English = default, German): You can select the language under **Settings** (buttons **System** / **Deutsch** / **English**; takes effect immediately) 

## Usage
- The app starts **offline** (no Bluetooth connection, no permission prompt). On startup, only `config.ini` and the most recently recorded CSV (if available) are loaded and displayed.
- **Start** requests Bluetooth permission if needed, reloads `config.ini`, resets the display to 0, and scans for the scooter. **Stop** turns Bluetooth off again (offline).
- **Pause / Resume**: pauses recording (no new points in the graph or CSV; Bluetooth stays connected). After **Resume**, recording continues in the same CSV and graph; paused time does not count toward elapsed time (`ETIME`), while `TIME` (clock time) shows the gap. If the connection drops during a pause, the paused state remains, and **Resume** reconnects if needed and continues.
- **Connection loss during recording** (e.g., scooter powered off, RF interference): the app keeps scanning for the scooter and automatically resumes in the same graph and CSV upon reconnecting (as with **Pause**, disconnected time does not count toward elapsed time; `TIME` shows the gap). This continues until **Stop** is pressed. A new CSV and a graph reset to 0 only happen after **Stop** followed by **Start**.
- Range bar below the graphs: drag the handles to adjust left/right bounds, or drag the bar itself to pan the zoomed window along the time axis.
- **File** tab: view any saved measurement CSV. **Settings** tab: edit configuration values.

## Testing Without a Scooter
Set Demo mode to `ON` in **Settings** for simulated values after pressing **Start**.

## CSV (`Downloads/VMax VX2 Pro/VMAX_VX2_Pro_<Date>_<Time>.csv`)
UTF-8 with BOM, columns in this order: `TIME` (`hh:mm:ss`), `ETIME` (`mm:ss.d` / `mm:ss,d` including tenths of a second), `SPEED`, `POWER`, `GEAR`, `TEMP`, `BATT`. Formatting follows the app language when recording starts:
- German: delimiter `;`, decimal separator `,`, `ETIME` `01:23,5`
- English: delimiter `,`, decimal separator `.`, `ETIME` `01:23.5`

When reading files (File tab, last recording), both formats are detected automatically.

## Building
1. Open the project folder in Android Studio (**File > Open**) and wait for Gradle sync to finish (internet connection required).
2. Phone: Enable **USB debugging** in Developer options; if it is grayed out, disable **Auto blocker** (*Automatische Sperre*) under **Security and privacy**.
3. Strings live in `app/src/main/res/values/strings.xml` (EN) and `values-de/strings.xml` (DE).To add another language, create a new `values-xx` folder with a translated `strings.xml` and update `res/xml/locales_config.xml`.
4. Connect the phone via USB and click **Run**, or build via **Build > Build APK(s)** (`app/build/outputs/apk/debug/`).

## Protocol / Parser (`ScooterProtocol.kt`)
Reverse-engineered from the Bluetooth log and analysis from `github.com/Ennar1991/ZydDash`: connect, MTU 251, notifications on `0000f1f2`/`0000f2f2`, send `A5 FF 00 00 00 00 00 5A` five times to `0000f1f1`, then `A5 02 FD 5A` (`poll_hex` in `config.ini`) roughly every 0.5 s. The scooter sends 25-byte packets (`AB ..`, CRC16-MODBUS) roughly every 120 ms. Parsed values are riding mode, battery %, speed, voltage × current (= power), and temperature. **No configuration commands are sent**. See comments in the source file for details.
Open questions: meaning of packet 2 and bytes 15/22; riding mode has only been observed with raw values `0` and `2`.

## License
This project is licensed under the [MIT License](LICENSE).\
Third-party libraries used (AndroidX, Jetpack Compose, Kotlin Coroutines) are licensed under the [Apache 2.0 License](THIRD-PARTY-LICENSES.md).

## Disclaimer
- **Unofficial Project:** This is an independent, private hobby project and is not affiliated with, endorsed by, or officially supported by VMAX Mobility GmbH or any of its subsidiaries. "VMAX" and "VX2 Pro" are trademarks of their respective owners.
- **Use at Your Own Risk:** This software is provided "as is", without warranty of any kind. The author assumes no liability for any damage to hardware, software, or data resulting from the use of this app.
- **Road Safety:** Do not operate or look at your smartphone while riding. Always obey local traffic laws and keep your full attention on the road.
