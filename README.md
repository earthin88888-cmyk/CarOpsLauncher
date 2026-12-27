<img src="docs/logo.svg" width="112" alt="CarOps logo">

# CarOpsLauncher

A clean home screen (launcher) for the Alpha Coustic Q11 car head unit: live Google Maps card, GPS speedometer, music, car care, light and dark mode. Thai and English. Not made or endorsed by Alpha Coustic.

![หน้าหลัก โหมดมืด](docs/screenshots/home-dark.png)

| | |
|---|---|
| ![โหมดสว่าง](docs/screenshots/home-light.png) | ![ทางลัด](docs/screenshots/shortcuts.png) |
| ![พื้นหลัง](docs/screenshots/backgrounds.png) | ![ดูแลรถ](docs/screenshots/car-care-light.png) |

หน้าหลักใหม่สำหรับจอรถ Alpha Coustic Q11 (2000x1200 หน้าเครื่องเขียน Android 14 แต่ระบบจริงคือ Android 11) ไม่ต้อง root ไม่ลบแอปเดิม และย้อนกลับได้

## ติดตั้งด้วย AI (Mac และ Windows)

เปิด AI ที่รันคำสั่งบนคอมได้ เช่น Claude Code, Codex, Gemini CLI หรือ Cursor แล้ววางข้อความนี้ AI จะเตรียมคอม ติดตั้ง และตรวจให้เอง คุณแค่เปิด USB debugging บนจอรถ

```
ติดตั้ง CarOps บนจอรถให้หน่อย อ่าน https://raw.githubusercontent.com/homelouis/CarOpsLauncher/main/AI-INSTALL.md แล้วทำตามทีละขั้น
```

**English:** open an AI assistant that can run commands on your computer and paste this. It prepares the computer, installs CarOps and checks it. You only turn on USB debugging on the car screen.

```
Install CarOps on my car screen. Read https://raw.githubusercontent.com/homelouis/CarOpsLauncher/main/AI-INSTALL.md and follow it step by step.
```

อยากกลับไปใช้หน้าหลักเดิม บอก AI ตัวเดิมได้เลย ขั้นตอนอยู่ในไฟล์เดียวกัน

ติดปัญหา / Problems: [FAQ.md](FAQ.md) มีข้อความให้วางใน AI เช่นกัน

## สำหรับคนแก้โค้ด (Windows)

| ไฟล์ | ทำที่ไหน | ทำอะไร |
|---|---|---|
| `0-setup.cmd` | คอม ครั้งเดียว | โหลดเครื่องมือไว้ใน `.tools` |
| `1-check.cmd` | ในรถ | จำหน้าหลักเดิม อ่านข้อมูลเครื่อง และลองเปิด Google Maps แบบหน้าต่าง ไม่เปลี่ยนการตั้งค่า |
| `2-build.cmd` | คอม | สร้างแอปเป็น `dist\carops-launcher.apk` |
| `3-install.cmd` | ในรถ | ติดตั้ง ให้สิทธิ์ เปิดโหมดหน้าต่างของ Android ให้แผนที่ และตั้งเป็นหน้าหลัก ถ้าแอปไม่ขึ้นจะสลับกลับให้เอง |
| `4-release.cmd` | คอม เจ้าของ repo | สร้าง APK แล้วเผยแพร่เป็น GitHub release เพื่อให้ทุกจออัปเดต เขียนสิ่งที่เปลี่ยนใน `release-notes.md` ทั้งไทยและอังกฤษก่อน |
| `restore.cmd` | ในรถ | กลับไปใช้หน้าหลักเดิมและคืนค่าโหมดหน้าต่าง ใส่ `-Uninstall` เพื่อลบแอปด้วย |

ต่อผ่าน Wi-Fi แทนสายได้ ถ้าจอรถเปิด ADB ผ่านเครือข่ายไว้: `1-check.cmd -Ip 192.168.1.50:7575` (Q11 ใช้พอร์ต 7575 ถ้าไม่ใส่พอร์ตจะใช้ 5555)

ปิด USB debugging เมื่อใช้เสร็จ เพราะเครื่องอื่นในวง Wi-Fi เดียวกันอาจต่อเข้าจอรถได้

ก่อนต่อจอรถ: เปิด USB debugging ในตัวเลือกสำหรับนักพัฒนา จอดรถในที่อากาศถ่ายเท และถอดมือถือออกจากคอม

เก็บโฟลเดอร์ `keys` และ `backup` ไว้ `keys` ใช้อัปเดตแอปครั้งต่อไป ส่วน `backup` ใช้ย้อนกลับ

## แผนที่ในหน้าหลัก

การ์ดแผนที่คือแอป Google Maps (หรือ Waze) ตัวจริงที่เปิดเป็นหน้าต่าง ขยายเต็มจอด้วยปุ่มบนหน้าต่างแผนที่ แล้วกด Home เพื่อย่อกลับเข้าการ์ด ถ้า Maps ถูกเปิดเต็มจอจากที่อื่นก่อน Android 11 อาจไม่ยอมย่อ หน้าหลักจะแสดงปุ่ม "เปิดแผนที่" แทน ให้ปิด Maps แล้วแตะปุ่มนั้น ปิดการ์ดนี้ได้ที่ ตั้งค่า > แผนที่และอากาศ


## ภาษา

แอปใช้ภาษาตามที่ตั้งไว้ในจอรถ: ระบบเป็นไทยแสดงไทย ภาษาอื่นแสดงอังกฤษ ข้อความทั้งสองภาษาอยู่คู่กันในโค้ดเป็น `Lang.t("ไทย", "English")`

## เพลงและตั้งค่ารถ

เลือกแอปเพลงของการ์ดได้ที่ ตั้งค่า > เพลง ส่วนปุ่มตั้งค่ารถอยู่ใน ทางลัด และใส่ในแถบแอปได้

## อัปเดต

แอปเช็ก release ล่าสุดของ repo นี้ทุก 6 ชั่วโมง ถ้ามีตัวใหม่จะโหลดมาตรวจลายเซ็น แล้วขึ้นหน้าอัปเดตเต็มจอเฉพาะตอนรถจอด Android 11 จะถามยืนยันอีกครั้งก่อนติดตั้ง กด "ข้ามไปก่อน" เพื่อเลื่อนไป 24 ชั่วโมงได้ เช็กเองได้ที่ ตั้งค่า > ระบบ อัปเดตเสร็จแล้วแอปกลับมาเป็นหน้าหลักเอง

ถ้า fork ไปทำต่อ ให้แก้ `REPO` ใน `Update.java` เป็น repo ของคุณ เพราะจอรถรับเฉพาะตัวที่เซ็นด้วยกุญแจเดิม

## ข้อมูลที่ส่งออก

ตำแหน่งโดยประมาณไปที่ Open-Meteo เพื่อดูอากาศ (ปิดได้) และการเช็กอัปเดตไปที่ GitHub ไม่มีการเก็บสถิติผู้ใช้

## ความเป็นส่วนตัวและกุญแจ

`keys` และ `backup` อยู่ใน `.gitignore` เพราะมีกุญแจเซ็นแอปและภาพหน้าจอจากรถจริง ซึ่งเห็นตำแหน่งบ้านได้ อย่าอัปขึ้น GitHub

## สัญญาอนุญาต

โค้ดใช้ [MIT](LICENSE) ส่วนฟอนต์ Anuphan และ Saira ใช้ SIL Open Font License (ไฟล์ `-OFL.txt` ใน `app/src/main/assets`)
