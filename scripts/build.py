"""Build against an installed IntelliJ SDK, without downloading an IDE or Gradle."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import zipfile
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--idea-home', default=os.getenv('IDEA_HOME'), help='Path to the 2022.2 baseline SDK')
parser.add_argument('--skip-tests', action='store_true')
args = parser.parse_args()
if not args.idea_home:
    parser.error('Pass --idea-home or set IDEA_HOME to an IntelliJ IDEA 2022.2 installation.')
idea = Path(args.idea_home)
if (idea / 'Contents').is_dir():
    idea /= 'Contents'
runtime = next((path for path in [idea / 'jbr/Contents/Home', idea / 'jbr', Path(os.getenv('JAVA_HOME', '/nonexistent'))] if (path / 'bin' / ('javac.exe' if os.name == 'nt' else 'javac')).exists()), None)
if not runtime or not (idea / 'lib').is_dir():
    parser.error('Set IDEA_HOME to IntelliJ IDEA 2022.2 and JAVA_HOME to JDK 17 if necessary.')
jars = [*sorted((idea / 'lib').glob('*.jar')), *sorted((idea / 'plugins/jcef-plugin/lib').rglob('*.jar'))]
classpath = os.pathsep.join(map(str, jars))
build = root / 'build'
classes = build / 'manual/classes'
tests = build / 'manual/tests'
for directory in (classes, tests):
    shutil.rmtree(directory, ignore_errors=True)
    directory.mkdir(parents=True)

def compile_java(source, output, dependencies):
    params = ['-proc:none', '-encoding', 'UTF-8', '--release', '17', '-cp', dependencies, '-d', str(output), *map(str, sorted(source.rglob('*.java')))]
    arguments = build / 'manual/javac.args'
    arguments.write_text('\n'.join('"'+value.replace('\\','\\\\').replace('"','\\"')+'"' for value in params), encoding='utf-8')
    subprocess.run([runtime / 'bin/javac', '@'+str(arguments)],check=True)

compile_java(root / 'src/main/java', classes, classpath)
resources = root / 'src/main/resources'
if not args.skip_tests:
    compile_java(root / 'src/test/java', tests, os.pathsep.join([str(classes), classpath]))
    runpath = [tests, classes, resources, *jars]
    subprocess.run([runtime / 'bin/java', '-cp', os.pathsep.join(map(str,runpath)), 'dev.fenbi.idea.Contracts'],check=True)
version = ET.parse(resources / 'META-INF/plugin.xml').findtext('version')
target = build / f'distributions/fenbi-java-{version}.zip'
target.parent.mkdir(parents=True, exist_ok=True)
jar = build / 'manual/fenbi-java.jar'
with zipfile.ZipFile(jar,'w',zipfile.ZIP_DEFLATED) as archive:
    for directory in (classes, resources):
        for file in sorted(directory.rglob('*')):
            if file.is_file(): archive.write(file, file.relative_to(directory))
with zipfile.ZipFile(target,'w',zipfile.ZIP_DEFLATED) as archive:
    archive.write(jar, 'fenbi-java/lib/fenbi-java.jar')
print(target)
