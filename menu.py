"""Souqbiza x VCS: picks the adapter and the pack, tests the connection, then flashes. Started by FLASH.bat."""
import glob
import os
import subprocess
import sys

import ipk_fw

HERE = os.path.dirname(os.path.abspath(__file__))
PACKS = [
    ("SPORT", "GT, Трек, Турбо  (GT, Circuit, Turbo)"),
    ("LUXE", "Роял, Алмаз, Сапфир  (Royal, Diamond, Sapphire)"),
    ("NEON", "Кибер, Лазер, Токио  (Cyber, Laser, Tokyo)"),
    ("DZAIR", "Сахара, Джурджура, Касба  (Sahara, Djurdjura, Casbah)"),
]
ADAPTERS = [("openport", "Tactrix OpenPort 2.0"), ("sm", "Scanmatik SM2 / SM2 PRO")]
LINE = "=" * 72


def say(text=""):
    print(text, flush=True)


def ask(text):
    try:
        return input(text).strip()
    except EOFError:
        return ""


def stopped():
    say("\nОстановлено, ничего не записано. / Stopped, nothing was written.")
    return 1


def pick(items, question):
    for i, (_, label) in enumerate(items, 1):
        say(f"  {i} = {label}")
    answer = ask(question)
    if answer in [str(i) for i in range(1, len(items) + 1)]:
        return items[int(answer) - 1][0]
    return None


def problem(path):
    """Reason why this file must not be flashed, or None."""
    if os.path.getsize(path) != 0x3C0000:
        return "файл повреждён / wrong size, file not complete"
    fw = ipk_fw.parse(path)
    return None if fw.is_valid else "; ".join(fw.errors) or "not valid"


def flasher(*args):
    return subprocess.call([sys.executable, "-u", os.path.join(HERE, "ipk_flash.py"), *args], cwd=HERE)


def main():
    say(LINE)
    say("  Souqbiza × VCS    Geely Coolray SX11 (SX11_A5)    RU / EN / FR")
    say("  Бесплатно, не для продажи. / Free, not for sale.")
    say()
    say("  Двигатель выключен, зажигание включено, зарядка 12 В подключена.")
    say("  Не отключайте питание. Закройте другие программы диагностики.")
    say("  Engine OFF, ignition ON, 12 V charger connected. Keep the power on.")
    say("  Close other diagnostic programs.")
    say(LINE + "\n")
    if not all(os.path.exists(os.path.join(HERE, n)) for n in ("ipk_flash.py", "driver.bin")):
        say("Файлов не хватает: распакуйте весь ZIP. / Files are missing: extract the whole ZIP.")
        return 1

    adapter = pick(ADAPTERS, "Адаптер / Adapter, 1-2: ")
    if not adapter:
        return stopped()
    say()
    packs = []
    for word, label in PACKS:
        for path in glob.glob(os.path.join(glob.escape(HERE), f"ipk_SX11A5_{word}-RU_*.bin"))[:1]:
            reason = problem(path)
            if reason:
                say(f"  x   {word}: {reason}")
            else:
                packs.append((path, f"{word:6s} {label}"))
    if not packs:
        say("Нет файлов прошивки ipk_....bin / No image in this folder: extract the whole ZIP.")
        return 1
    image = pick(packs, "Пакет / Pack: ")
    if not image:
        return stopped()

    link = ["--interface", "j2534", "--j2534-name", adapter, "--txid", "0x721", "--rxid", "0x729"]
    say("\n---- 1 / 2: проверка связи, ничего не записывается")
    say("            connection test, nothing is written")
    result = flasher("none", "--probe", "--arm", *link)
    mode = []
    if result:
        say()
        if result == 3:
            say("[!] Щиток отвечает, но его номер не 0007211C20: эти файлы не для него.")
            say("    Чужая прошивка может навсегда испортить щиток. Остановитесь здесь.")
            say("    The cluster answers, but its number is not 0007211C20: these files are")
            say("    not made for it and may ruin it for good. Stop here.")
        else:
            say("[!] Нет связи, ничего не записано. / No connection, nothing was written.")
            say("    - драйвер адаптера установлен, адаптер подключён к USB")
            say("      adapter driver installed, adapter on USB")
            say("    - разъём OBD вставлен до конца, зажигание включено")
            say("      OBD plug pushed in fully, ignition on")
            say("    - другие программы диагностики закрыты / other programs closed")
        say("\n    Только если ЭТОТ щиток погас после прерванной прошивки, введите BLACK")
        say("    Only if THIS cluster went black after a stopped flash, type BLACK")
        if ask("BLACK, Enter = стоп / stop: ").upper() != "BLACK":
            return stopped()
        mode = ["--recover"]

    say("\n---- 2 / 2: ЗАПИСЬ В ЩИТОК / WRITING TO THE CLUSTER")
    say("     " + os.path.basename(image))
    say("     Ждите слова ГОТОВО. / Wait for the word DONE.")
    if ask("YES = начать / start: ").upper() != "YES":
        return stopped()
    say()
    if flasher(image, "--sbl", "driver.bin", *link, "--sbl-addr", "0x28000800", *mode, "--arm"):
        say("\n[!] Прошивка остановилась. НЕ ОТКЛЮЧАЙТЕ ПИТАНИЕ ЩИТКА.")
        say("    Запустите FLASH.bat ещё раз с тем же пакетом. Чёрный экран до этого нормален.")
        say("    The flash stopped. KEEP THE CLUSTER POWERED. Run FLASH.bat again with the")
        say("    same pack. A black screen until then is normal.")
        return 1
    say("\n" + LINE)
    say("  ГОТОВО. Щиток перезапустится сам. / DONE. The cluster restarts by itself.")
    say(LINE)
    return 0


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(errors="replace")
    sys.exit(main())
