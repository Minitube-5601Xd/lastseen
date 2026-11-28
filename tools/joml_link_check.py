"""JomlLinkTest: revisa el bytecode del jar y falla si alguna llamada a JOML usa una clase concreta
de JOML como PARÁMETRO (Quaternionf, Vector3f, Matrix4f...). Ese tipo de firma es la que cambió entre
versiones (dot(Quaternionf) -> dot(Quaternionfc)) y produjo el NoSuchMethodError de 1.3.0.
Los tipos de interfaz (...fc), los campos públicos y los constructores sin JOML son seguros."""
import re, subprocess, sys, zipfile, tempfile, os
jar = sys.argv[1]
tmp = tempfile.mkdtemp()
zipfile.ZipFile(jar).extractall(tmp)
classes = [os.path.join(r, f) for r, _, fs in os.walk(tmp) for f in fs if f.endswith('.class')]
out = subprocess.run(['javap', '-c', '-p'] + classes, capture_output=True, text=True).stdout
refs = set(re.findall(r'Method (org/joml/\w+)\.([\w<>"]+):\(([^)]*)\)', out))
bad = []
for cls, m, params in sorted(refs):
    concrete = [t for t in re.findall(r'Lorg/joml/(\w+);', params) if not t.endswith('c')]
    print(('MAL ' if concrete else 'ok  ') + f'{cls}.{m}({params})')
    if concrete: bad.append((cls, m, params))
print(f'{len(refs)} llamadas distintas a JOML, {len(bad)} con parámetros concretos')
sys.exit(1 if bad else 0)
