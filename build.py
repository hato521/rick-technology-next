"""Build the 1.20.1 Forge modules using JDK 17 and the prepared Forge toolchain."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
DEFAULT_ADDON = ROOT / "toolchain/addon/rick-technology-next-addon"


def run_java(arguments, name, work):
    def quote(arg):
        return '"' + str(arg).replace("\\", "\\\\").replace('"', '\\"') + '"'
    args_file = work / (name + ".args")
    args_file.write_text("\n".join(map(quote, arguments)), encoding="utf-8")
    logfile = work / (name + ".log")
    with logfile.open("w", encoding="utf-8") as log:
        proc = subprocess.run(["java", "-Dfile.encoding=UTF-8", "-Duser.language=en", "@" + str(args_file)],
                              stdout=log, stderr=subprocess.STDOUT)
    if proc.returncode:
        raise SystemExit(logfile.read_text(encoding="utf-8", errors="replace")[-12000:] + "\n" + str(logfile))
    print("PASS", name, flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--addon", type=Path, default=DEFAULT_ADDON)
    parser.add_argument("--btc", action="store_true")
    parser.add_argument("--compile-only", action="store_true")
    parser.add_argument("--base", type=Path, help="Release base JAR for building BTC independently")
    args = parser.parse_args()
    addon = args.addon.resolve()
    cache, prepared = addon / ".build-cache", addon / "build"
    metadata = ROOT / "src/main/resources/META-INF/mods.toml"
    standalone_btc = metadata.is_file() and 'modId="rick_technology_btc"' in metadata.read_text(encoding="utf-8")
    building_btc = args.btc or standalone_btc
    project = ROOT / "btc" if args.btc and not standalone_btc else ROOT
    work = project / "build"
    work.mkdir(exist_ok=True)
    deps = [cache / a["filename"] for a in json.loads((addon / "dependencies.lock.json").read_text())["artifacts"]
            if a["scope"] == "dependency"]
    mapping = prepared / "srg-to-mojmap.tsrg"
    def remap(source, target, libs, reverse, label):
        cmd = ["-Xmx2G", "-jar", cache / "fart.jar", "--input", source, "--output", target,
               "--map", mapping, "--threads", "4"]
        if reverse:
            cmd.append("--reverse")
        for lib in libs:
            cmd.extend(["--lib", lib])
        run_java(cmd, label, work)

    patched = addon.parents[1] / "forge-server/libraries/net/minecraftforge/forge/1.20.1-47.4.0/forge-1.20.1-47.4.0-server.jar"
    server_named = ROOT / "build/forge-server-patches-named.jar"
    server_named.parent.mkdir(exist_ok=True)
    if not server_named.exists() or patched.stat().st_mtime > server_named.stat().st_mtime:
        patch_tmp = server_named.with_suffix(".tmp.jar")
        remap(patched, patch_tmp, [prepared / "minecraft-srg.jar", cache / "forge-1.20.1-47.4.0-universal.jar", *deps], False, "map-forge-server")
        patch_tmp.replace(server_named)
    access = ROOT / "build/compile-access"
    access.mkdir(exist_ok=True)
    tool = addon / "build_tools/ForgeCompileAccess.java"
    compile_mc = ROOT / "build/minecraft-forge-compile.jar"
    if not compile_mc.exists() or tool.stat().st_mtime > compile_mc.stat().st_mtime:
        cp = os.pathsep.join(map(str, deps))
        run_java(["com.sun.tools.javac.Main", "--release", "17", "-classpath", cp, "-d", access, tool], "compile-access", work)
        run_java(["-cp", str(access) + os.pathsep + cp, "ForgeCompileAccess", prepared / "minecraft-mojmap.jar", compile_mc], "apply-access", work)
    deps.append(next((addon.parents[1] / "forge-server/libraries/com/google/code/findbugs/jsr305").glob("*/*.jar")))
    libraries = [server_named, compile_mc, prepared / "forge-mojmap.jar", *deps]
    if not building_btc:
        # Compile against the same optional ABI as the client mixins. Never embed the mod.
        filename = "sound-physics-remastered-forge-1.20.1-1.5.1.jar"
        sound_physics = work / filename
        if not sound_physics.is_file():
            url = "https://cdn.modrinth.com/data/qyVF9oeo/versions/x0sJ9PeR/" + filename
            with tempfile.TemporaryDirectory(dir=work) as download:
                part = Path(download) / filename
                urllib.request.urlretrieve(url, part)
                with zipfile.ZipFile(part) as jar:
                    jar.getinfo("com/sonicether/soundphysics/world/CachingClientLevel.class")
                part.replace(sound_physics)
        libraries.append(sound_physics)
    if building_btc:
        base = args.base.resolve() if args.base else ROOT / "build/rick_technology-dev.jar"
        if (standalone_btc and not args.base) or not base.is_file():
            raise SystemExit("Pass --base with a compatible base release JAR")
        run_java(["-cp", os.pathsep.join(map(str, deps)), project / "build_tools/CheckBaseVersion.java",
                  project / "src/main/resources/META-INF/mods.toml", base], "check-base-version", work)
        named = base
        if args.base:
            named = work / "base-release-named.jar"
            remap(base, named, [prepared / "minecraft-srg.jar", cache / "forge-1.20.1-47.4.0-universal.jar", *deps], False, "map-base-dependency")
        libraries.insert(0, named)
    name, version = ("rick_technology_btc", "0.0.2beta8") if building_btc else ("rick_technology", "1.0.4beta12")
    with tempfile.TemporaryDirectory(dir=work, prefix="javac-") as tmp:
        classes = Path(tmp)
        run_java(["com.sun.tools.javac.Main", "--release", "17", "-encoding", "UTF-8", "-proc:none",
                  "-cp", os.pathsep.join(map(str, libraries)), "-d", classes,
                  *sorted((project / "src/main/java").rglob("*.java"))], "compile", work)
        dev = work / (name + "-dev.jar")
        with zipfile.ZipFile(dev.with_suffix(".tmp.jar"), "w", zipfile.ZIP_DEFLATED) as jar:
            for folder in (classes, project / "src/main/resources", project / "src/generated/resources"):
                for f in sorted(folder.rglob("*")):
                    if f.is_file() and ".cache" not in f.relative_to(folder).parts:
                        jar.write(f, f.relative_to(folder).as_posix())
        dev.with_suffix(".tmp.jar").replace(dev)
    if not args.compile_only:
        dist = project / "dist"
        dist.mkdir(exist_ok=True)
        out = dist / (name + "-1.20.1-" + version + ".jar")
        tmp = work / "production.tmp.jar"
        remap(dev, tmp, libraries, True, "map-production")
        with zipfile.ZipFile(tmp) as jar:
            if jar.testzip() or f'version="{version}"' not in jar.read("META-INF/mods.toml").decode():
                raise ValueError("Invalid release archive or version")
        tmp.replace(out)
        print(out)


if __name__ == "__main__":
    main()
