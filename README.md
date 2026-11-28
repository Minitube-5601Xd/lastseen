# LASTSEEN.jar

> Algo se quedó en este servidor. Era un jugador. No sabe salir.

Plugin de terror psicológico *slow-burn* para **Paper 26.3** (Java 25). Sin mods en el cliente y
sin ProtocolLib: solo API soportada de Paper. Desde 1.5 hay un **resource pack opcional** (el
servidor lo envía solo; los jugadores no instalan nada). Sin él, todo sigue funcionando.

> **1.5.0-beta:** compilada contra la API, con pruebas sin servidor, pero **no probada todavía en un
> Paper 26.3 de verdad**. Los sonidos del pack son de relleno.

## Compilar

```bash
mvn package            # -> target/LASTSEEN-1.5.0-beta.jar
python3 tools/make_pack.py build/pack LASTSEEN-pack-1.5.0-beta.zip   # el resource pack (imprime su sha1)
```

- Necesitas **JDK 25** (las clases de `paper-api` 26.x están compiladas para Java 25).
- Dependencia: `io.papermc.paper:paper-api:26.3.build.242-stable` (`provided`). Desde 26.1 Paper
  ya no usa `-R0.1-SNAPSHOT`. Cualquier build 26.3 sirve: cámbialo en `<paper.version>` si quieres.
- Al pasar de NULL a LASTSEEN la carpeta de datos cambia a `plugins/LASTSEEN/`. Si existía
  `plugins/NULL/config.yml`, se copia como `legacy-null-config.yml` (solo referencia).

## Comandos · alias `/lseen`

`/lastseen` o `/lastseen info` muestra la ayuda (corta, por grupos); `/lastseen info <comando>`
da la sintaxis, el permiso, los alias y ejemplos. **story** e **info** son para todos; el resto
pide `lastseen.admin` (op por defecto). Los errores dicen qué falta y cómo se usa.

| Grupo | Comando | Qué hace |
|---|---|---|
| Todos | `/lastseen story [nº\|libro\|todo]` | La historia como **wiki**: índice con secciones clicables, páginas con «anterior/siguiente», o como libro |
| Todos | `/lastseen cuaderno` | **[1.5]** Tu cuaderno: los documentos que TÚ has encontrado, con índice (alias `notebook`, `notas`) |
| Todos | `/lastseen info [comando]` | Ayuda (alias `help`, `ayuda`) |
| Admin | `/lastseen status` | Estado general (antes era `info`): presencia, casa, sesiones, seguridad, etapa y ritmo de cada jugador |
| Admin | `/lastseen debug [jugador\|perf [reset]\|memory]` | Log en consola / estado EN VIVO de un jugador / coste / lugares recordados |
| Admin | `/lastseen list` | Encuentros, etapa mínima, peso, variantes |
| Admin | `/lastseen stage <jugador> [1-6\|auto]` · `presence [0-100]` | Etapa / presencia global |
| Admin | `/lastseen director [jugador]` | **[1.3]** En qué punto del ritmo está cada uno (calma, inquietud, hallazgo, peligro) |
| Admin | `/lastseen protect <add <radio> [nota]\|list\|remove <nº>\|check>` | **[1.3]** Zonas donde NUNCA se construye; `check` dice si donde estás se podría y por qué no |
| Admin | `/lastseen cleanup <entities\|structures\|all> [tipo\|#id]` | Quita figuras / deshace estructuras |
| Admin | `/lastseen pack [enviar [jugador]]` | **[1.5]** Quién tiene el resource pack / volver a enviarlo |
| Admin | `/lastseen reload` | Recarga `config.yml` (apaga el modo caos) |
| Pruebas | `/lastseen test <grupo\|atajo> [variante] [jugador]` | Lanza algo YA (sin azar ni cooldowns). Si no puede, dice **por qué** |
| Pruebas | `/lastseen chaos [on\|off\|multiplicador]` | **MODO CAOS**: muchísimos eventos (y el director, 20 veces más rápido) |

Atajos de `test`: `hunt`, `follow`, `routine`, `gaze`, `standin-hostile`, `tibicena`,
`tibicena-hostile`, **`below-hostile`**, **`borrowed`**, **`borrowed-reveal`**. Variantes por
nombre: `test entity borrowed watch|follow|wrong|reveal|reveal-hostile`,
`test entity below-one wall|wall-hostile|corridor|behind`, `test entity watcher peek`...
Estructuras sin construir: **`test structure prooferia-house check`** (dice el sitio o por qué
ninguno es seguro).

## Encuentros

**Entidades** (`entities.*`): `watcher`, `tibicena`, `stand-in`, `tenant`, `below-one`,
`last-resident`, `rerun`, `absent`, **`borrowed`** (nuevo), `theprooferia`.
**Anomalías** (`anomalies.*`): sonidos, `false-message` (fragmentos sin remitente), `ghost-chat`
(raro: líneas del registro de 2016), `fake-join`, `fake-advancement`, `fake-death`, `server-log`,
`flicker`, `console-echo`, bloques falsos, `lone-torch`, `lost-time`, `compass-drift`, `sign-shift`.
**Estructuras** (`structures.*`): `prooferia-house`, `nerd-pole`, `echo-house`, `archive-sign`.

## Novedades 1.5.0 BETA — que se vea

Beta porque los sonidos y la música del pack son **placeholders** (hechos con `tools/make_pack.py`),
y porque nada de esto se ha probado aún en un servidor 26.3. `config-version: 14`: la migración
quita dos opciones muertas y cambia el equilibrio **solo** donde seguías con el valor de serie
(copia en `config-v13-backup.yml`).

### El resource pack (GitHub Release, sin abrir puertos)

1. Crea una Release en tu repo (p. ej. `v1.5.0-beta`) y sube `LASTSEEN-pack-1.5.0-beta.zip` como asset.
2. Copia el enlace **del asset** (acaba en `.zip`, empieza por `https://github.com/.../releases/download/...`).
3. En `config.yml`: `resource-pack.enabled: true`, `url:` ese enlace. El `sha1` ya viene puesto para el
   zip de esta beta; si cambias el zip, pon el nuevo (`sha1sum el.zip`) o déjalo vacío.
4. `/lastseen reload` y `/lastseen pack enviar`. Al entrar, a cada jugador le sale la pregunta del
   pack (TLauncher incluido). `required: false`: quien diga que no, juega con lo vanilla.

Qué trae: modelos de la Tibicena (pelo, cuernos de verdad, hocico con nariz, garras, penacho en la
cola), el **motor** de las persecuciones en vez del zumbido, música por etapas con mucho silencio
(`music.*`), sonidos propios (pasos y respiración de la Tibicena, la mina, golpes), el **apagón**
negro de verdad, el visor de la cámara y los iconos de móvil/mensaje. Para tus sonidos: cambia cada
`.ogg` de `assets/lastseen/sounds/` por el tuyo con el mismo nombre (`LEEME.txt` dentro del pack
tiene la lista; mono salvo la música).

### Más cosas que se ven, menos texto

- **Ritmo:** `categories` pasa a chat ×0.5, consola ×0.5, sonido ×0.8, mundo ×1.2, entidades ×1.4,
  estructuras ×1.3. Los mensajes falsos (`false-message`, `fake-join/death/advancement`, `server-log`,
  `console-echo`, `ghost-chat`, `self-message`) pesan menos de la mitad. El director suelta muchos
  menos fragmentos (`director.fragment-weight: 0.5`, susurros de la calma 0.3 → 0.12). Las pistas de
  Abel no cambian: el texto que queda es el que lleva a algún sitio.
- **`preset: lento | normal | intenso`** encima de todo (probabilidad y cooldowns).
- **`pacing`:** al entrar cuesta arrancar (x0.35 → x1 en 10 min) y en sesiones de más de 2 h y media afloja.
- **Lo que se mueve solo** (`poltergeist`): una puerta, trampilla, verja, cofre o barril que tienes
  delante se abre o se cierra. Vuelve a su estado. Nunca cierra una puerta contigo dentro.
- **Un parpadeo** (`blackout`): un único negro, corto. A veces, un paso detrás.
- **Corrupción** (`corruption`): un trozo del mundo que miras, en cuadros negros y magenta, unos
  segundos. Solo para ti y sin tocar ningún bloque de verdad.
- **Visitas a casa** (`home-visit`): si pasas 10 min a más de 64 bloques de tu cama, al volver puede
  que la puerta esté abierta, una antorcha cambiada de sitio o haya «pan» en un cofre. Nunca delante de ti.
- **Solo uno lo ve** (Tibicena, `solo-sighting`): con alguien al lado, mirando hacia el mismo sitio,
  a veces aparece solo para uno. La cámara sí la ve: **la foto es la prueba** (en un marco la ve todo el mundo).

### Las entidades

- **THEPROOFERIA** ya no «huye» al amanecer (`hunt.end-at-dawn: false`) ni al acercarte. Caza de día
  solo si le has provocado (`day-if-provoked`).
- **Se puede pelear:** THEPROOFERIA (60), Below-One hostil (30). No mueren: se **rompen** y vuelven.
  THEPROOFERIA vuelve algo más rápido cada vez (+8 %, hasta x1.4) y con más presencia.
- **Los Prestados** solo se transforman si estás a menos de 20 bloques (`reveal.transform-distance`).
- **La Tibicena curiosa:** gestos mientras espera tu respuesta (ladea la cabeza, olisquea, parpadea
  despacio, la cola), respuestas que cambian, preguntas nuevas, saludo según llueva o sea de noche.

### La galería, como una mina de agua

La galería de memoria tiene ahora boca de **mampostería** con **arco de medio punto**, **atarjea**
(el canalillo de piedra) hasta un **estanque** pequeño y un **respiradero** que sube del túnel a la
loma con una reja. Todo forrado: el agua no se escapa (comprobado bloque a bloque en las pruebas).
Si me pasas fotos de Los Llanetes o de otras minas de agua de Gran Canaria, la ajusto.

### LA OTRA ABERTURA (mazmorra de un solo uso)

En la etapa 5+, pisar la placa del hueco sellado abre, UNA vez por servidor, un pozo con escalera y
un túnel inundado de 46 bloques sin una luz: carteles de Abel, su cofre medio hundido (**Documento
19: el móvil de Abel**, y su linterna), voces que no son de quien parecen... y al fondo, el final.
Se deshace sola cuando no queda nadie dentro. Prueba: `/lastseen test dungeon` (`dungeon close` la cierra).

### El cuaderno

Cada documento que encuentras (libros, el atril, las fotos, los carteles de la habitación de abajo,
de la galería y del refugio) se apunta en **tu** cuaderno: `/lastseen cuaderno`. 19 documentos.

### Config

Fuera: `anomalies.abel-clue.victim-name` y `entities.theprooferia.hunt.path-speed-multiplier` (no
hacían nada). Nuevas: `preset`, `presets`, `pacing`, `resource-pack`, `music`, `dungeon`,
`anomalies.poltergeist|blackout|corruption|home-visit`, `entities.tibicena.models|solo-sighting`,
`hunt.end-at-dawn|day-if-provoked|can-be-hurt|health|stagger-ticks|broken-presence`,
`below-one.hostile.can-be-hurt|health`, `borrowed.reveal.transform-distance`, `chase-drone.pack-motor`.

### Pruebas nuevas

`test poltergeist`, `test blackout`, `test corruption`, `test homevisit`, `test tibicena-solo`
(necesita a otro jugador cerca), `test dungeon`, `test camera`. `/lastseen status` enseña el ritmo,
el pack y el estado de la otra abertura.

## Novedades 1.4.4 — lo que sale en las fotos

Config `config-version: 13` (se migra sola).

### La cámara fotografía cuerpos
- Ahora salen en la foto jugadores, animales, monstruos, aldeanos, barcas, vagonetas, objetos tirados y
  **las figuras de LASTSEEN**. Se dibujan con su profundidad, igual que los bloques: un árbol tapa a la
  vaca y la vaca tapa el árbol de detrás.
- **Las figuras** (la Tibicena, el Observador, Los de Abajo, Los Prestados…) son piezas de BlockDisplay, y
  se copia cada una **tal cual está**: su bloque, su posición, su giro, su escala y su postura. Salen
  exactamente como son en ese instante, con los ojos encendidos si brillan. También sale la placa negra
  de la cara borrada de THEPROOFERIA.
- **Jugadores y criaturas** salen como modelos de cajas de su forma, girados hacia donde miran:
  - humanoide de 32 «píxeles» como el de Minecraft, con piel, pelo, camiseta, pantalón y ojos (y la nariz
    de los aldeanos);
  - cuadrúpedos, con su cabeza y su cola;
  - creeper, araña y gallina.
  - Cada tipo tiene sus colores. Los jugadores, una camiseta de color fijo según su nombre.
  - Los agachados salen agachados y las crías, más pequeñas.
- **La cámara ve lo que HAY:** también una figura que en ese momento solo se le está enseñando a otro
  jugador.
  - No salen los invisibles, los jugadores ocultos (vanish), los soportes marcador, los textos ni las
    cajas de golpes.
  - El THEPROOFERIA de verdad nunca sale con su propia figura.
- **Opciones:** `camera.capture-entities: true` y `camera.max-entities: 120`.
- **Cómo funciona:** las entidades se copian en el hilo principal y se dibujan fuera, como el resto de
  la foto. Sin JOML: los giros se calculan a mano.

### El Invitado Largo ahora se llama la Tibicena (también en el código)
- **Clases:** `LongGuest` → `Tibicena` y `GuestFriend` → `TibicenaFriend`.
- **Encuentro, sesiones y textos:** el encuentro `long-guest` pasa a `tibicena`. Cambian también las
  sesiones `tibicena:*` y los textos de pantalla (el nombre del chat del secreto: `TIBICENA:`).
- **Pruebas:** `test tibicena`, `test tibicena-hostile`, `test tibicena-lore`. Los nombres viejos
  (`longguest…`) siguen funcionando, pero ya no salen al tabular.
- **Migración v13:** **mueve** `entities.long-guest` a `entities.tibicena` con todo lo que tenías.
  También cambia la lista de peligrosos, el zumbido de persecución y las cadenas. Los lugares
  recordados y los contadores guardados se renombran solos al cargar.
- **Arreglo de paso:** los pasos viejos de la migración (1.3 → 1.4 → 1.4.1) buscaban los valores nuevos
  con la ruta vieja. Sin el arreglo, el bloque y la tenacidad de la Tibicena se habrían borrado al
  migrar una config antigua. Las pruebas lo comprueban con configs reales de 1.3.1 y 1.4.1.

### Foto del 20-11, más discreta
- Las cañas y las tuneras ya no tapan la foto. Ahora son siete cañas secas del color de la roca, medio
  perdidas entre la maleza, y dos o tres palas de tunera verde gris abajo a la izquierda.
- Se intuyen, pero lo que se mira es la abertura (también en el PDF).

**Pruebas:** `test camera` y fotografía a alguien. `test tibicena-hostile`. `test photo segunda-entrada`.

## Novedades 1.4.3 — la tibicena curiosa, el que mantiene y el final

Config `config-version: 11`. Se migra sola: solo cambia lo que siga con el valor de serie.

### La historia se muda a Valsequillo
- Crespo (Valleseco) pasa a ser **La Barrera, Valsequillo de Gran Canaria**.
- Escenario real: el Barranco de San Miguel, los bancales y caminos de tierra, el Barranquillo de las
  Hoyas y la **mina de agua de Los Llanetes**, con la boca tapiada, la fecha 14-4-1914 en el dintel y
  la «campana» de ventilación del barranquillo.
- **Lo inventado:** la desaparición y «la otra abertura».
- **Parte III**, ahora «Los Llanetes», está reescrita: quedan en la parada de La Barrera, bajan entre
  bancales, pasan por la boca tapiada y suben hasta la campana.
- **Capítulo nuevo, «Valsequillo»:** Ale, que es de allí, reconoce los nombres. Su abuelo le dice
  «no vayas», y recuerda la copla del perro de San Miguel.
- **Documentos:** cambian la llamada al 112 («Por Los Llanetes. En Valsequillo.»), el recorte, la nota
  05 y los carteles de la galería de memoria (LOS LLANETES, y el dintel 14-4-1914).
- **Fotos:** la del 20-11 ahora tiene tuneras y cañas.
- **Aviso de ficción:** los lugares son reales y lo que pasa en ellos, no. Las minas son privadas y
  peligrosas.
- La migración cambia el aviso y los carteles solo si seguían como venían.

### Arreglos
- **La tibicena no se dejaba saludar.** Había tres motivos:
  - si alguna vez le habías pegado, quedabas bloqueado **para siempre**;
  - después de cada conversación había un tiempo de espera de 4 minutos sin aviso;
  - la ventana para saludar no coincidía con el giro.

  Ahora:
  - se saluda **solo mientras se da la vuelta**, con **3 agachadas** mirándole o «hola» en el chat;
  - si le pegas, esa noche no se deja (no para siempre);
  - el giro es más lento (`body-turn-speed 1.2`);
  - ya de cara, si estás a menos de 10 bloques o llevas un arma, viene sin esperar;
  - las apariciones de lejos no se dejan: solo miran;
  - la variante que se gira sale desde la etapa 3 (antes 5);
  - con `debug: true` el admin ve en la barra de acción por qué se ignora un saludo.
- **Atriles que no se abrían** (casa de Abel, puesto): el libro se metía en una copia del atril y se
  perdía. Ahora se abren como el diario y nunca se quedan vacíos.
- **Casa de Abel sin camino:**
  - antes, un solo bloque dudoso (o un chunk descargado) tiraba el camino entero;
  - ahora se salta solo ese trozo;
  - en lo llano el camino a veces tiene dos bloques de ancho;
  - el resultado de `test path` dice cuántos bloques tiene.
- **Galería:** el agua llega hasta la escalera (antes se cortaba dos bloques antes).
- **Casa de Abel:** sin el escalón de la terraza y sin el almacén a medias.
- **Habitación de abajo:**
  - fuera los bloques oscuros del suelo;
  - vuelve el cartel de espaldas contra la pared, **ABEL NO SALIÓ**, que hay que agacharse para leer.
- **Fotos:** sin la antorcha de más junto a la puerta (8-11); en el epílogo, las antorchas lejanas son
  más pequeñas y tenues.

### Historia (novela, libro del juego y PDF, todo del mismo archivo)
- **Las llamadas.**
  - 20:07: Juan Manuel llama al 112 («Su voz.» «Nada. No oí nada.»).
  - 20:31: llamada entrante desde el teléfono de Abel, 41 segundos, agua de fondo.
  - 23:15: la madre de Abel avisa a la Guardia Civil.
- **Voces con estilo propio:**
  - chat del juego: ventana oscura con `<nombre>`;
  - mensajes de móvil u ordenador: burbujas;
  - llamada: transcripción con barra lateral.
- **Los documentos del mundo salen del Archivo de la novela:** lo que lees en un cofre es lo que dice
  el PDF.
  - Hay 18 documentos, cada uno en un sitio (`LORE.md` §4).
  - Ya no hay versiones extendidas ni duplicados: una sola LO QUE RECUERDO, las coordenadas dentro de
    «Los Llanetes», sin la segunda copia como libro ni notas de recuperación repetidas.
  - El diario del atril también sale de la novela (Documento 18).
- **Fechas:** el pendrive aparece el 4 de octubre de 2026 y la última sesión es el 26 de noviembre.
- **La estatua vuelve** a la loma, rediseñada como la tibicena: cuernos, hocico, cola, piernas al revés
  y un brazo demasiado largo.
- **Menos presencias, más tibicena:**
  - el Inquilino pasa a ser parte de Los que se quedaron (Last Resident);
  - la Repetición pasa a ser parte de la Posición vacía (Absent);
  - los Prestados son más raros;
  - el Observador está casi siempre detrás de un tronco.
- **PDF:** sin el anexo de lugares, solo la historia.
- **Periódico:** el recorte es de **Canarias7** (fijo; ya no hay periódico configurable). La noticia está
  reescrita y el aviso de ficción dice que Canarias7 nunca la publicó.

### Nuevo
- **La cámara compacta** (está en el último cofre de abajo; `/lastseen test camera`).
  - **Cómo funciona:** clic derecho → el servidor fotografía lo que tienes delante. Copia los chunks
    y lanza un rayo por píxel fuera del hilo principal, con luz, niebla y la fecha naranja. Te da la
    foto como mapa.
  - **La figura:** a veces sale en la foto aunque no esté en el mundo, y los árboles la tapan bien.
  - **Dónde se guardan:** `plugins/LASTSEEN/photos/`.
- **El que mantiene.**
  - Al amanecer vuelven las antorchas rotas del camino y las flores de Abel.
  - La lámpara de Abel se apaga en la etapa 5.
  - La puerta de Abel se abre en la 6.
- **EL FINAL**, una vez por mundo (etapa 6, de noche, cerca del camino, o `/lastseen finale confirm`).
  1. Las antorchas se apagan una a una.
  2. La puerta de Abel se abre.
  3. La placa de la galería hace clic.
  4. `last_position updated`.
  5. `World saved successfully.`

  Después, la tibicena no vuelve.
- **Secreto:**
  - con atención 10, una sola vez, alguien escribe «juanma» con el nombre de Abel;
  - los logros del secreto ya no se anuncian a todo el servidor.
- **La voz de la tibicena** solo usa nombres de gente desconectada (`voice.only-offline`).
- **Las dos casas** salen antes y con más facilidad: desde la etapa 2, con más peso.

**Pruebas:**
- `test longguest-hostile`: acércate a menos de 30 bloques y agáchate 3 veces mientras gira;
- `test camera`;
- `test statue`;
- `test path`;
- `finale confirm`.

### Revisión de 1.4.3 (mismo número de versión, `config-version: 12`)
- **La cámara ya no rompe el clic.**
  - El error era `missing required data class org.bukkit.Color` en `Camera.shoot`: en 26.3 la partícula
    `FLASH` pide un color.
  - Ahora se le da el color que pida su tipo de datos.
  - Si una versión futura cambia otra vez, la foto se hace igual, sin destello, en vez de dar error.
  - Lo mismo con el corazón del secreto.
- **El recorte es de Canarias7:**
  - lunes 21-11-2016, noticia completa: Guardia Civil, Protección Civil, vecinos, perros, el 112 y el
    062, y la nota a lápiz al margen;
  - la novela cuenta cómo llegó a la ampliación;
  - la migración quita `lore.newspaper-name` y actualiza el aviso si era el de serie.
- **Habitación de abajo:** el cofre de las capturas (y de la cámara) pasa al otro lado de la escalera de
  mano, bajo la antorcha.
- **Tibicena curiosa:** se le puede saludar mientras se da la vuelta y también un instante después,
  antes de abrir los ojos.

**Sin probar en 26.3:** no lo he podido arrancar en un servidor 26.3 real. Compila contra la API, pasan
las pruebas fuera del servidor (estructuras, novela, documentos, migración, render de la cámara con un
mundo falso) y el JAR pasa el control de JOML. La cámara usa `BlockData.getMapColor()`; si en 26.3 no
existiera, la foto saldría en gris en vez de dar error.

## Novedades 1.4.2 (segunda parte) — «El último registro» como canon

Sigue siendo la versión **1.4.2**: no cambia el número, pero la config pasa a `config-version: 10`
(se migra sola y respeta lo que hayas tocado).

### La historia completa, dentro del plugin
- La novela **«El último registro»** (la V3 del ODT, ampliada) está en
  `src/main/resources/lore/el-ultimo-registro.txt`.
  - Ese archivo es la fuente única del libro del juego **y** del PDF, así que los dos dicen siempre
    lo mismo.
  - Tiene prólogo, 9 partes con 34 capítulos, epílogo, el archivo con 17 documentos, el apéndice de las
    presencias, el canon y una nota de ficción.
- `/lastseen story` abre el **tomo I**. Hay 4 tomos, porque Minecraft corta los libros a 100 páginas.
  - Cada tomo tiene un índice pulsable y un enlace al siguiente.
  - `/lastseen story 3` abre el tomo III.
  - `/lastseen story chat [capítulo]` lo muestra en el chat.
- Para corregir o ampliar el texto sin recompilar, pon una copia en
  `plugins/LASTSEEN/lore/el-ultimo-registro.txt` y usa `/lastseen reload`.
- Capítulos nuevos respecto al ODT:
  - las normas del spawn;
  - Devercly también lo vio;
  - la foto con flash de la entrada;
  - La cámara;
  - La galería de memoria;
  - El puesto;
  - La otra abertura;
  - la última captura del epílogo;
  - los documentos 13 a 17.

### Lugares nuevos o rehechos (todos con BuildGuard y registro para deshacer)
- **La casa de Abel + el camino** (`abel-path`, sustituye a la caseta sin puerta):
  - una casa pequeña con base de piedra, una terraza con flores y la lámpara que le puso Juanma;
  - un atril con PARA CUANDO VUELVAS;
  - un camino de tierra con antorchas irregulares que va de puerta a puerta siguiendo el terreno.
- **La casa de Juan Manuel**:
  - cartel THEPROOFERIA sobre la puerta;
  - en la habitación de abajo, los carteles del canon, la figura de bloques oscuros tumbada en el
    suelo y un cofre con las capturas.
- **La galería de memoria** (`abel-gallery`, en 1.4.2 «de Crespo»): cartel «CRESPO · de memoria · no es la
  real» y un cofre con la foto del 20/11.
- **El puesto de 2026** (`investigation`) y los **refugios de Devercly** (`devercly-shelter`, hasta 3).
- La estatua de la colina (`abel-statue`) ya no sale sola: en el canon, la figura está en la
  habitación de abajo. Se puede seguir probando con `/lastseen test statue`.

### Documentos y fotos
- Hay 17 documentos repartidos por los lugares; `LORE.md` §4 dice dónde está cada uno. Algunos detalles:
  - frases tachadas;
  - una página vacía;
  - la «segunda copia»;
  - `last_position` con `status: unresolved`.
- **Fotos de verdad:** cuatro mapas dibujados píxel a píxel por el plugin. Son la captura del 8/11, la foto
  con flash de la cámara, la abertura del 20/11 y la última captura.
  - Siguen funcionando tras reiniciar.
  - Para verlas: `/lastseen test photo [clave]`.
- Ya no aparecen la llamada a emergencias ni la declaración: contradecían la V3.

### Entidades
- **THEPROOFERIA**: en la caza lleva su skin con **la cara borrada**, una placa negra sobre la cara que
  sigue a la cabeza.
- **Tibicena / Invitado Largo**:
  - ahora tiene **cola**;
  - **la voz**: a veces, cuando te das cuenta de que está, alguien conocido te llama por tu nombre en
    el chat;
  - sus apariciones de la historia miran la casa de Abel.
- Las pistas de `abel-clue` siguen el orden de la novela, etapa a etapa, sin repetirse.

### Revamp del secreto del Invitado Largo (`LORE.md` §8)
- **Las caricias no salían.** El manejador del clic derecho comparaba el modo con el que se creó la
  conversación (siempre «hablar»), no el actual, así que nunca contaba una caricia. Además, el corazón
  se encogía hasta ser casi invisible.
- Ahora:
  - cuentan el clic derecho (sobre él o al aire), agacharse a su lado y un clic izquierdo suave,
    siempre mirándole la cabeza a ≤4,5 bloques;
  - cada caricia da un corazón grande y el corazón de vainilla;
  - lo que te deja tocar depende de la atención (cabeza, orejas, cuello, pecho);
  - hay escenas nuevas: el empujón con la cabeza, el corazón que se deforma, «Tu mano es… caliente.»,
    «Hueles… diferente cuando estás así.», «Nadie se queda.».
- **Ya no hacen falta comandos.**
  - La variante hostil solo empieza a girarse si estás a ≤30 bloques (`hostile.turn-distance`).
  - Si no te acercas, cuando apartas la vista está un poco más cerca.
  - Mientras se gira o se queda quieto se le puede saludar (agacharse dos veces o «hola»): se para a
    medio giro.
  - Las apariciones normales también se pueden saludar desde lejos: viene despacio hasta ti.
- Nuevo:
  - de noche, «Estabas solo.» / «Ya no.»;
  - «Caricias.» junto al árbol;
  - en tu casa, «Aquí hueles más fuerte.»;
  - con atención 10, «¿Quieres quedarte un rato?» (logro ESTA NOCHE).

### Arreglos
- El corazón del secreto empezaba a escala 1 y se encogía: ahora empieza grande.
- Una conversación iniciada a mitad del giro no sabía que venía de la variante hostil: ahora espera
  un tick.

**Pruebas:** `test path`, `test post`, `test shelter`, `test gallery`, `test photo`, `test friendly`,
`test company`, `test longguest-hostile`.

**Sin probar en 26.3:** igual que antes, no lo he podido arrancar en un servidor 26.3 real. Compila
contra la API, pasan las pruebas fuera del servidor (incluidas las de estructuras con un servidor
falso) y el JAR pasa el control de JOML.

## Novedades 1.4.2 — persecuciones fluidas

### Por qué se paraban al perseguir (arreglado)
La causa principal: la ruta apuntaba al bloque de los **pies** del jugador. Al correr se salta todo
el rato, y en el salto ese bloque está en el aire: la búsqueda fallaba, se **tiraba** la ruta y la
figura se quedaba quieta hasta el siguiente cálculo (hasta 5 ticks). Ahora:
- el objetivo es el **suelo bajo el jugador** (salte, caiga o esté en una losa);
- si un cálculo falla, **sigue la ruta que tenía** en vez de pararse;
- la ruta se **acorta en línea recta** cuando todo el pasillo es transitable (con margen a los
  lados para no cortar esquinas): ya no va en zigzag de bloque en bloque;
- una ruta nueva empieza por el punto que tiene **delante**, nunca por uno que ya ha pasado;
- si un punto queda a menos de un paso, lo salta en el mismo tick (velocidad constante);
- el Invitado Largo anda con una zancada larga y fluida (`gait: stride`); antes se quedaba quieto
  6 de cada 20 ticks a propósito, y parecía lag. La migración cambia `lurch` → `stride`.
Los Prestados siguen parándose a propósito (galope, trompicones): es su forma de moverse.

### Además
- Un secreto con el Invitado Largo. Está en `LORE.md` §8 (con spoilers); `/lastseen test friendly`.
- Los clics derechos sobre las cajas de golpes ahora llegan a quien los espera (antes se cancelaban
  antes de registrarse).

## Novedades 1.4.1 — pasan cosas

- **Mucho más ritmo** (sin modo caos): revisión cada 5 s (antes 10), probabilidad 0,035 (antes
  0,012), 75 s mínimo entre cosas al mismo jugador (antes 7 min), 45 s de gracia al entrar (antes
  10 min), todos los cooldowns a la mitad (`timing.cooldown-multiplier`), etapas más rápidas
  (`thresholds-minutes: [0, 20, 55, 110, 180, 260]`) y el director con calmas de 1,5-3 min (antes
  6-12). En la práctica: algo cada 2-4 minutos. Para volver al ritmo lento de 1.4: `check-interval-
  seconds: 10`, `base-chance-per-check: 0.012`, `player-min-gap-seconds: 420`.
- **Los hostiles e interactivos se quedan más**: la caza de THEPROOFERIA dura 3-5 min (antes 1,5-2,5);
  el Invitado Largo hostil persigue 55 s (antes 30) y se rinde 4 veces menos; los Dobles hostiles 50 s
  (antes 20); Los de Abajo 35 s (antes 14); Los Prestados 50-60 s y tardan el doble en perderte; su
  rutina, seguirte, visitarte y su vigilia duran casi el doble. Los que desaparecen al acercarte
  (Observador, Ausente, Residente) siguen igual: es lo suyo.
- **Caos aún más caos**: x60 (antes x30), cooldowns al 0,5 %, variantes hostiles x15, 3 tiradas por
  revisión, hasta 3 cosas a la vez sobre el mismo jugador, el director 50 veces más rápido y además
  de las tiradas normales.
- **Andan como jugadores** (siluetas: Los de Abajo, el Invitado Largo, el Observador...): la cadera
  baja justo lo que pierde la pierna inclinada (los pies se quedan en el suelo y el cuerpo sube y
  baja con cada paso), los brazos van un poco por detrás de las piernas, la cadera gira con el paso y,
  paradas, respiran. Y ya no se quedan **congeladas a mitad de paso** cuando se paran (antes solo se
  animaban al moverse; ahora cada tick que nadie las mueve se asientan).
- **El zumbido de la persecución** (`chase-drone`): mientras THEPROOFERIA o el Invitado Largo te
  persiguen de verdad, seis capas de sonidos vanilla (portal, vagoneta, fuego, faro, latido del
  warden, guardián anciano) lanzadas cada 1-3 ticks con el tono muy grave y movido: se vuelven un
  ruido distorsionado que sube cuanto más cerca está. Al acabar la persecución se corta de golpe. Solo
  lo oye el perseguido. Se puede activar para los demás hostiles en `chase-drone.entities`.
- **Distorsión suelta** (anomalía `distortion`, también la usa el director): ráfagas cortas de
  zumbido, una voz que no se entiende o estática de radio. `/lastseen test distortion [drone|voice|static]`.
- Un huevo de pascua pequeño (ver `LORE.md`).
- Migración v7 → v8: lo que siga con el valor de serie de 1.4.0 pasa al nuevo; lo que hayas ajustado
  se respeta (probado: 73 valores cambian en una config 1.4.0 sin tocar).

## Novedades 1.4.0 — El último registro (la desaparición de Abel)

La historia es nueva: ya no es una venganza que corrompe el mundo, sino la desaparición de Abel en
un barranco de Gran Canaria el 19/11/2016, y Juan Manuel (THEPROOFERIA), que estaba con él y volvió
solo. Todo es ficción (ver `LORE.md`, sección 0). `/lastseen story` la cuenta entera, en un libro.

### Qué cambia
- **Historia y textos**: wiki nueva (16 capítulos, ~85 páginas de libro), diario del atril por
  etapas, documentos (registro del 19/11, recorte de prensa con periódico inventado, transcripción
  del 112, declaración, `recuperacion.txt`, `last_seen.txt` con las coordenadas reales tachadas),
  fragmentos sin remitente, chat de 2016, carteles, muertes y frases de THEPROOFERIA. Se retiró todo
  lo del canon anterior (la venganza, `mundo_pre111`, el foso).
- **Pistas por etapa** (`abel-clue`): una vez por jugador, en orden, solo las de su etapa (tabla en
  `LORE.md` §5). Y "<Abel> no" debajo de un mensaje tuyo, muy de vez en cuando.
- **Sitios nuevos** (todos con BuildGuard y registro para deshacer): la **habitación de abajo**
  dentro de la casa (quita el horno), la **estatua** inacabada, el **camino de Abel** con la caseta
  sin puerta, la **galería de agua** (verja abierta, túnel inundado y forrado, salida tapada, la
  cámara sellada con la placa). Abrir el barril de abajo le enfada.
- **THEPROOFERIA**: fase nueva `vigil` (en los sitios de Abel, mirando al bosque; si te acercas gira
  la cabeza, dice algo y deja de estar). Si el THEPROOFERIA de verdad juega, **sale para todos menos
  para él** (`while-real-player-online: others`; antes no salía para nadie).
- **El Invitado Largo**: plan corporal propio — 3,95 bloques, pelo negro, cuello adelantado, cabeza
  pequeña ladeada, hocico, **dos cuernos curvados hacia atrás**, ojos rojizos apagados (a veces sin
  ojos). Variante nueva `lore`: mira la casa desde el bosque, al final del camino, o hacia abajo
  encima de la cámara; si apartas la vista se va o aparece más cerca.
- **Los de Abajo**: otra vez con la **forma exacta de un jugador** hecha del bloque de la pared
  (`shape: player`; la de 1.3 en `shape: hunched`).
- **Etapas**: TODO puede salir en TODAS las etapas; las altas lo hacen más frecuente, sobre todo
  THEPROOFERIA, el Invitado Largo, Los Prestados, los Dobles y Los de Abajo (`stage-scaling`). Por qué
  "desaparecían" cosas en etapas altas: desde la 5 el Director elegía de una lista fija que no tenía
  estructuras, anomalías ni muchas variantes; ahora tiene un "tiro libre" a todo el registro. Y
  `min-stage` ya no bloquea, solo reduce.
- **Caos**: solo `/lastseen chaos on|off`.

### Cómo probarlo
| Comando | Qué hace |
|---|---|
| `/lastseen test house` | su casa (con la habitación de abajo: quita el horno) |
| `/lastseen test statue` · `path` · `gallery` | los sitios de Abel (necesitan la casa; añade `check` para solo comprobar) |
| `/lastseen test vigil` | Juan Manuel en un sitio de Abel, mirando al bosque |
| `/lastseen test longguest-lore` | el Invitado Largo donde dice la historia |
| `/lastseen test longguest` | el Invitado Largo de lejos (para ver los cuernos) |
| `/lastseen test clue [id]` | la siguiente pista de tu etapa (o una concreta) |
| `/lastseen test below-hostile` | Los de Abajo con forma de jugador |
| `/lastseen stage <jugador> 6` | ver el diario y las pistas finales |
| `/lastseen chaos on` | muchos más eventos para todos |

### Config nueva (v7)
`stage-scaling.*`, `director.free-roll-weight`, `entities.theprooferia.while-real-player-online`,
`.variants-floor`, `.vigil.*`, `.lines.vigil`, `.lines.hidden-room`, `.grudge.hidden-room-presence`,
`entities.long-guest.horn-block/snout-block/eye-light/eyes-visible-chance/lore.*`,
`entities.below-one.shape/crouch`, `structures.abel-statue/abel-path/abel-gallery.*`,
`structures.prooferia-house.fixed-sign-lines`, `anomalies.abel-clue.*`, `passive.abel-reply.*`,
`lore.cast.proo-real-name/missing/owner1/owner2`.
**Migración 1.3.1 → 1.4** (copia en `config-v6-backup.yml`): todo valor que siga siendo el de serie
de 1.3.x pasa al de 1.4 (los textos de la historia nueva, el Invitado Largo de lana...); lo que
hayas cambiado se respeta. Probado con la config real de 1.3.1: 31 valores cambian.

## Novedades 1.3.1 — arreglo del crash y Los Prestados de verdad

### El crash `NoSuchMethodError: Quaternionf.dot(Quaternionf)` (prioridad cero)
**Causa**: el plugin se compila contra `paper-api 1.21.4` (la única versión de la API que hay en la
caché de Maven), que trae **JOML 1.10.8**. Paper 26.3 carga **su propia** JOML, más nueva, en la que
`dot` recibe la interfaz `Quaternionfc`. El bytecode pedía `dot(Lorg/joml/Quaternionf;)F`, que ya no
existe: compila, pero revienta al enlazar. Lo usaba `Silhouette.same()`, que se llama en **cada**
actualización de cualquier silueta: por eso fallaban el Observador, el Invitado Largo (y Los de
Abajo, y Los Prestados al levantarse).
**Arreglo**: `same()` compara con los campos públicos `x/y/z/w` (existen en todas las versiones),
en `JomlCompat`. No se añade ni se sombrea ninguna JOML (Paper ya trae la suya: meter otra
crearía dos copias de la misma clase). **Guardia**: `tools/joml_link_check.py` (`python3 tools/joml_link_check.py target/LASTSEEN-1.4.1.jar`) revisa el
bytecode del jar y falla si alguna llamada a JOML usa una clase concreta como parámetro; con el
jar 1.3.0 detecta exactamente este fallo, con el 1.3.1 da 0.
Además: los errores de enlace (`LinkageError`) ya no se escapan. Antes, uno dentro de una sesión
salía del bucle de sesiones (la sesión rota nunca se quitaba y las demás se congelaban), y en un
comando daba "An internal error occurred". Ahora la sesión se cierra y se limpia, y el comando dice
qué ha fallado (traza completa en la consola).

### Los Prestados: transformaciones por especie
Antes los tres animales se levantaban en la misma forma humanoide con otro color. Ahora cada
especie tiene su anatomía, su forma de moverse y su ataque (`puppet/Forms.java`):

| | La Res (vaca) | El Vellón (oveja) | El Cebado (cerdo) |
|---|---|---|---|
| Cuerpo | 4 patas de ~3 bloques, rodillas al revés; cuello largo hacia ABAJO, cabeza más baja que el cuerpo, gira 180º y da tirones | lana en alto sobre 6 patas negras con las rodillas por encima (araña); sin cabeza: la cara (ojos desparejos) da vueltas alrededor de la lana | 3 tramos que serpentean, 4 brazos pálidos con los codos en alto (gatea mal), cabeza del revés con los ojos debajo del hocico |
| Moverse | acecha despacio → se para en seco → galopa; gira el cuerpo despacio | se dispara 7 ticks y se congela 11; giros secos de golpe | constante, temblando |
| Atacar | se para a 9 bloques mirándote y carga; embiste con el cuello (alcance 3.2) y te lanza | se deja caer encima y te aplasta contra el suelo | mordiscos cortos y rápidos |
| Repeler | 6 golpes | 4 golpes | 5 golpes |

**Cuándo se transforma**: si le **pegas** (en cualquier variante), si te le echas encima
mirándole, o por la variante rara `reveal`. **Cómo**: convulsión (rígido, la cabeza se te clava,
crujidos) → en el mismo tick se oculta el animal y aparece la forma **plegada con el tamaño del
animal** → se despliega en ~1,2 s, interpolado → abre los ojos → caza. El animal se **borra** en el
cambio y la forma pasa a ser la figura de la sesión: nunca hay dos. La forma tiene una caja de
golpes invisible (`Interaction`) para poder ahuyentarla. Si te mata, te vas, cambias de mundo, se
descarga el chunk o se apaga el plugin, todo se limpia (las piezas no son persistentes y van
marcadas).

### Más fiabilidad al probar
- `/lastseen test` **reintenta** hasta `testing.force-retries` (4) veces si no encuentra sitio (casi
  siempre es mala suerte con los puntos al azar). Los encuentros normales no reintentan.
- Si un encuentro falla a medias, se borran las figuras que hubiera creado sin sesión (nada huérfano).
- `/lastseen test borrowed-hostile [cow|sheep|pig]`, `/lastseen test watcher-peek`.

### `/lastseen story` abre el libro
Por defecto abre el libro de la historia completa, con **índice pulsable** (cada capítulo salta
a su página). En el chat: `/lastseen story chat`. Ocupa ~64 de las 100 páginas que admite un libro.

### Configuración nueva (v6)
`entities.borrowed.provoke.*`, `.transform.*`, `.forms.cow|sheep|pig.*` (gait, move-speed,
damage, reach, attack-cooldown-ticks, hits-to-repel, stagger-ticks, pursuit-seconds, head-limit,
body-turn, charge-distance, blocks…), `testing.force-retries`. **Migración 1.3 → 1.3.1** (copia en
`config-v5-backup.yml`): las claves de persecución de `reveal.hostile.*` que seguían de serie se
retiran (ahora van por especie); un daño personalizado se copia a las tres formas; lo demás se
respeta y se avisa en la consola.

### Cómo probarlo
1. `/lastseen test watcher` y `/lastseen test longguest-hostile` → ya no hay `NoSuchMethodError`.
2. `/lastseen test borrowed` → pégale al animal. O directamente
   `/lastseen test borrowed-hostile sheep` (y `cow`, `pig`). `/lastseen debug <tú>` muestra la fase,
   el despliegue, la ruta y el aguante que le queda.
3. `/lastseen story` → libro; pulsa un capítulo del índice.

## Novedades 1.3 — la última sesión

### Cambios (resumen)
- **Seguridad de estructuras** (crítico): rastreo de lo que tocan los jugadores, zonas protegidas,
  lista blanca de lo que se puede sustituir, margen "natural" alrededor de la caja completa,
  pendiente/barranco/cuevas, recomprobación al colocar cada bloque con anulación y deshacer.
- **Parpadeo del Invitado Largo arreglado de raíz** (ver abajo).
- **Cacería de THEPROOFERIA persistente**: 96 bloques, sin límite de golpes, espera escondido y
  reintenta si pierde la ruta (45 s), se recoloca hasta 4 veces, tramo final directo, 90-150 s
  ampliables a 300 mientras te tenga cerca. Sigue sin abrir puertas.
- **Invitado Largo hostil**: deja de mirar → gira el cuerpo entero → quieto → se le abren los
  ojos blancos → viene a zancadas (media = correr, picos más rápidos). 7 de daño, 3 golpes.
- **Los de Abajo, rehechos**: camuflaje con la roca de la pared, señales de vida, se despliegan,
  algunos atacan (rápido y corto, en cuevas).
- **Los Prestados** (nuevo): vacas/ovejas/cerdos falsos; raro: se levantan (cambio estable en un tick).
- **Observador**: se echa atrás si le miras de frente y reaparece tras otro árbol más lejos.
- **Ausente**: si llegas hasta él, gira la cabeza de golpe y encoge hasta no estar.
- **Inquilino / Último Residente**: más oportunidades (más distancia, aldeas con gente, casas no
  de jugadores detectadas con el rastreo y las camas conocidas).
- **Ojos blancos** que se ven en la oscuridad (Invitado Largo, Los de Abajo, Los Prestados).
  El Observador sigue negro y sin cara.
- **Chat**: fuera el chat de jugadores falsos; fragmentos sin remitente según el sitio.
- **Historia canónica nueva** (19/11/2016) en `/lastseen story` (wiki), diario, 6 documentos,
  casa (ampliación inacabada, el foso), frases, descripciones. **Refugio de Reconexión eliminado.**
- **Director de ambiente** a partir de la etapa 5.
- **Comandos**: ayuda real, `status`, `protect`, `director`, wiki navegable.
- Config **v5** con migración automática.
- El **libro de la historia** (`/lastseen story libro`) se pagina por líneas reales (13 por página,
  ancho medido con la fuente del juego): ningún texto se sale de la página.

### El parpadeo del Invitado Largo: la causa
Cada pieza de la silueta se enviaba como matriz 4×4 (`setTransformationMatrix`). El servidor la
descompone en traslación + rotación + escala + rotación, y el cliente interpola esas partes. Las
extremidades del Invitado son finas y con dos anchos iguales: esa descomposición **no es única**
y, de un tick a otro, salían rotaciones distintas (equivalentes). Al interpolar entre ellas, el
cuerpo se retorcía, se aplastaba o parpadeaba, sobre todo al girar la cabeza (que reenviaba todo).
Además el giro del cuerpo iba en el yaw de la entidad (salto instantáneo) y la cabeza relativa
se interpolaba (deslizamiento), y `Puppet.step()` reponía la cabeza en la dirección de la marcha
en cada paso, peleándose con la mirada lenta.
**Arreglo**: cada pieza se envía como `Transformation` explícita (un cuaternión continuo), el
giro del cuerpo va dentro de la transformación, solo se reenvía lo que cambia, y el movimiento ya
no sobrescribe la cabeza. Probado: girar la cabeza 90º deja el cuerpo idéntico (no se reenvía);
girar el cuerpo 360º es continuo; ninguna pieza cambia de escala al girar o andar.

### Seguridad de estructuras: cómo funciona
No hay forma de saber qué bloques puso un jugador **antes** de instalar el plugin, así que se
combinan capas conservadoras (si una falla, el sitio se rechaza y se busca otro; si no hay
ninguno, no se construye):
1. **Rastreo** (`safety.yml`): poner, romper, cubos, carteles, azada/pala/hacha, explosiones →
   se marca la columna. Nada se construye a menos de `touched-margin` (16) de una columna marcada.
2. **Zonas protegidas** (`/lastseen protect`), radio del spawn y de las **camas de todos los
   jugadores, también desconectados**.
3. **Lista blanca**: cada bloque que se va a tocar (cimientos, paredes, techo, foso) tiene que ser
   aire, planta baja o terreno natural simple. Troncos, menas, cultivos, hojas puestas a mano,
   cualquier bloque con datos → rechazo.
4. **Margen** de `margin` (8) alrededor de la caja completa, de `scan-below` a `scan-above`: todo
   tiene que parecer generado por el mundo (tablones, cristal, antorchas, raíles, lana, aldeas... →
   rechazo). Así tampoco se construye **al lado** de una base.
   Los troncos **tumbados** (casas, tejados, vigas) cuentan como "de jugador": cerca de un árbol
   caído el sitio también se rechaza, que es lo seguro.
5. Ningún contenedor/cartel ajeno en `container-radius` (32) y chunks poco habitados.
6. **Terreno**: pendiente (`max-fill`/`max-cut`), barrancos en el borde, cuevas bajo el suelo, agua.
7. **Al colocar**: cada bloque se vuelve a comprobar. Si apareció algo (o se descargó el chunk), la
   construcción **se para y se deshace sola**.
8. Todo cambio se registra; `cleanup` solo restaura lo que sigue como lo dejó LASTSEEN.

### Configuración nueva (v5)
`structures.safety.*`, `structures.remove-reconnect-rooms`, `director.*`, `lore.cast.*`,
`lore.fiction-notice`, `lore.fragments.*`, `entities.borrowed.*`, `entities.below-one.wall.*` y
`.hostile.*`, `entities.long-guest.hostile.*` (`still-*`, `body-turn-speed`, `gait`, `eye-block`),
`entities.theprooferia.hunt.patience-seconds|extend-while-close|max-total-seconds`,
`entities.watcher.peek.flinch-after-ticks|relocate-*`, `entities.absent.interrupt-*`,
`entities.last-resident.allow-populated-villages`, `anomalies.ghost-chat.record-weight`.
Movimiento hostil común (cualquier sección `hostile`/`hunt`): `move-speed`, `gait`, `damage`,
`reach`, `attack-cooldown-ticks`, `max-hits` (0 = sin límite), `lose-sight-ticks`,
`max-pursuit-distance`, `patience-seconds`, `repositions`, `recalc-ticks`, `max-nodes`.

**Migración 1.2 → 1.3**: copia en `config-v4-backup.yml`. Todo valor que siga siendo el de serie
de 1.2 pasa al de serie de 1.3 (textos de la historia, pesos, velocidades); lo que hayas cambiado
se respeta (la consola dice cuántos). Lo que ya no existe (el Refugio, frases retiradas) se quita
solo si seguía como venía. Los Refugios ya construidos se retiran al arrancar (respetando bloques
tocados por jugadores).

### Cómo probar lo nuevo
1. `/lastseen stage <tú> 5`, `/lastseen presence 50`. Para todo a la vez: `/lastseen chaos`.
2. **Seguridad**: junto a tu base, `/lastseen protect check` → "aquí NO se construiría: ...".
   `/lastseen test structure prooferia-house check` → dónde iría (sin construir).
3. **Invitado Largo**: `/lastseen test longguest` (quieto, gira la cabeza: el cuerpo no debe
   moverse ni parpadear). `/lastseen test longguest-hostile`: mírale hasta que gire el cuerpo.
   Huye a una casa y cierra la puerta.
4. **Cacería**: de noche, `/lastseen test hunt`; rodea muros, corre lejos: sigue. `/lastseen debug <tú>`
   muestra "esperando ruta" cuando estás donde no llega. Tírale una esmeralda.
5. **Cuevas** (Y<40, oscuro): `/lastseen test entity below-one wall`, acércate a la pared.
   `/lastseen test below-hostile` para el que ataca.
6. **Animales**: `/lastseen test borrowed`, `test entity borrowed wrong`, `test borrowed-reveal`,
   `test entity borrowed reveal-hostile`.
7. **Observador** en un bosque: `/lastseen test entity watcher peek`; mírale fijo: se echa atrás y
   reaparece tras otro árbol. **Ausente**: `test entity absent` y corre hacia él.
8. **Historia**: `/lastseen story`; su casa (`test structure prooferia-house`): ampliación, foso,
   tres cofres, diario.
9. **Director**: `/lastseen director <tú>` (con `chaos` los tiempos van x20).
10. Al acabar: `/lastseen cleanup all`, `/lastseen chaos off`, `/lastseen stage <tú> auto`.

## Novedades 1.2 y cómo probarlas

### MODO CAOS (para probar de verdad)

```
/lastseen chaos          # alterna on/off
/lastseen chaos on
/lastseen chaos 100      # on, con la probabilidad x100 (por defecto x30)
/lastseen chaos off
```

Mientras está activo: probabilidad de cada revisión ×30 (o lo que digas), cooldowns al 2 %,
variantes hostiles ×6, **sin huecos** entre eventos (ni por jugador ni globales), sin periodo de
gracia al entrar, sin límite de eventos simultáneos, y todos los jugadores se tratan como etapa 5
como mínimo. Sigue sin hacer nada en pleno combate. Afecta a **todos** los conectados, no se guarda,
y se apaga con `/lastseen chaos off`, `/lastseen reload` o reiniciando. `/lastseen info` lo muestra.
Valores en `testing.chaos` (con `enabled: true` arranca activado: no lo dejes así en el server).
Para que pase aún más: baja `timing.check-interval-seconds` y recarga.

### "No path to player" — arreglado

La causa real: el "conductor" (zombi invisible) pedía ruta el **mismo tick** en que aparecía.
El pathfinder de Paper/vanilla no calcula rutas si la entidad no está en el suelo
(`PathNavigation#canUpdatePath`), así que siempre devolvía `null`; además el rango de seguimiento
del zombi (35) cortaba búsquedas largas y `hasPath` da falso a mitad de un salto.

Ahora (`hunt.method: waypoints`, por defecto) LASTSEEN calcula su **propia ruta A\*** sobre los
bloques (sube 1, baja hasta `max-drop`, no corta esquinas, evita lava/fuego/cactus/agua, trata
puertas cerradas y vallas como paredes) y mueve la figura por los puntos. Antes de aparecer
comprueba que hay ruta desde un sitio que no ves; si no hay ninguno, la prueba **falla y dice
por qué** (`no hay ruta: ...`). Si durante la caza se queda sin ruta: se queda mirando, se
recoloca una vez *fuera de tu vista* a 14-22 bloques, o se va. **Nunca se teletransporta delante
de ti.** El método antiguo sigue disponible (`method: pathfinder`, ahora con espera a tocar suelo).

### Lo demás

| Novedad | Cómo probarla |
|---|---|
| Miradas: THEPROOFERIA, los dobles, el Observador y el Invitado giran **solo la cabeza**, con retraso y error | `/lastseen test gaze`, `/lastseen test entity theprooferia distant` |
| Doble hostil: contacto visual → deja de copiar → se gira (la cabeza no) → hace algo que tú no hiciste → se acerca → ataca | `/lastseen test standin-hostile` (solo en el server, te copia a ti) |
| Invitado Largo hostil: gira la cabeza muy despacio → quieto → se acerca → corre | `/lastseen test longguest-hostile` |
| THEPROOFERIA más humano: rutina (cofre, cama, mesa, quieto) con frases de verdad | `/lastseen test routine` |
| Rencor: romper su casa o sacar cosas de sus cofres le enfada 24 h | rompe un bloque de su casa y mira `/lastseen debug <tú>` (cadena `proo-grudge`) |
| Casa ampliada: parches, cofre de comida, nombres de los aldeanos | `/lastseen test structure prooferia-house` |
| `/lastseen story` crece con lo que pasa en el servidor (1.3: ahora es la wiki completa) | `/lastseen story` |

Contramedidas (para que sea justo): todos se rinden si rompes la línea de visión el tiempo
suficiente o te alejas; tienen golpes máximos (`max-hits`), duración máxima y cooldowns largos;
nunca atacan en espectador; con otro jugador cerca THEPROOFERIA no caza.

## Novedades 1.1 y cómo probarlas

Prepara: `/lastseen stage <tú> 5`, `/lastseen presence 50`, `/lastseen debug`.

**Observador negro puro.** Ahora es una silueta de 6 BlockDisplay con brillo forzado a 0.
- En un bosque, de día: `/lastseen test watcher distant`. Debe verse negro absoluto, sin cara ni textura.
- `test watcher hill` (busca una colina), `test watcher crossing`, `test watcher recognition`.
- Proximidad: tras `test watcher distant`, camina hacia él. A ~20 bloques se gira hacia ti, y o
  bien se mete detrás de un árbol y ya no está, o se estrecha hasta ser una línea (con silencio).
- Si prefieres el cuerpo de 1.0: `entities.watcher.body: mannequin`.

**Detrás de ti.** `test watcher behind` y no te muevas. Gírate: desaparece en cuanto lo ves
(2 ticks). Si no te giras, se va solo a los 10 s. No aparece si vuelas, nadas, estás en un
vehículo o en combate (15 s desde el último golpe dado o recibido).

**El Invitado Largo.** Al aire libre: `test entity long-guest distant` (60-110 bloques, en lo alto).
Míralo un rato: ~3.9 bloques, extremidades finas y largas. Acércate a <32: se estrecha y no está.
Otras: `walk`, `structure` (junto a su casa o a un sitio recordado), `behind`.

**Su casa v2.** `test structure prooferia-house`. Prueba en una ladera: el suelo es la mediana del
terreno, con cimientos de tierra (máx. 3) y un escalón alrededor. `/lastseen info` dice dónde.
Dentro: cama (blanca), horno, mesa, estantería, maceta, antorchas, cartel en la pared, escalera a
una segunda planta sin terminar; fuera, corral vacío con campana, huerto de trigo y un camino.

**El diario.** Clic derecho en el atril de su casa. Cada jugador lee un libro distinto (etapa,
quién lo leyó antes, lo que vieron otros, cuántas veces lo has abierto). Ábrelo dos veces.
En casas de 1.0 el atril del corral hace de diario.

**THEPROOFERIA "ask".** Lleva una esmeralda/pan/cama roja/pico de hierro y `test entity theprooferia ask`.
Te la pide. Tírasela: la coge y deja caer una "nota" con unas coordenadas. Inofensivo siempre.
`test entity theprooferia behind`. Cacería con otro jugador a <16 bloques: solo se deja ver.

**Archivo y memoria.** Tras ver al Observador (marca `watcher-sighting`, ver `/lastseen debug memory`):
`test structure archive-sign coords` pone un cartel cerca de ese sitio con las coordenadas de su casa.
`test structure archive-sign trace` (necesita que él haya visitado a OTRO jugador), `... devercly`.
`test anomaly sign-shift` cerca de cualquier cartel de LASTSEEN sin mirarlo: al mirarlo dice otra cosa;
aléjate 40 bloques y vuelve a ser el real. `test watcher return` lo hace volver a donde lo vieron.

**Story.** Entra con una cuenta sin op: `/lastseen story` abre el libro. Desde consola, se imprime.

**Rendimiento.** `/lastseen debug perf` tras un rato de juego.

## Garantías

- **Ningún dato real de jugadores se toca.** La historia vive en `story.yml` y `structures.yml`.
- **Las bases no se tocan.** Puertas, antorchas y bloques "raros" cambian solo en el cliente
  (`sendBlockChange`) y siempre se restauran. Las estructuras pasan las 8 capas de seguridad
  de arriba (1.3) y quedan registradas para deshacerse.
- **Sin restos.** Las figuras no son persistentes, llevan una marca y se eliminan al recargar
  chunks, al descargar mundos, al salir el jugador y al apagar el plugin. Cada pieza de cada
  silueta está registrada: la limpieza tras un fallo nunca borra una figura viva.
- **Fallos a mitad de construcción.** El registro de estructuras se guarda cada 2 s mientras se
  construye: si el servidor cae, lo colocado ya está anotado y se puede deshacer.
- **Restauración segura.** `cleanup` solo restaura bloques que siguen exactamente como los dejó
  LASTSEEN, y solo retira cofres cuyo contenido es el que puso él. Dice cuántos dejó sin tocar.
- **Config.** Al actualizar, `config.yml` se migra sola (copia en `config-v2-backup.yml`). Solo se
  cambian valores que seguían en su valor por defecto antiguo; los tuyos se respetan.
- **Sin lag.** Una tarea para el cerebro (cada 10 s), una para las sesiones (solo trabaja si
  hay alguna), una para el rastro (1 muestra/s). Construcción por tandas.
- **Escasez.** Con la config por defecto, en una tarde normal pasan pocas cosas, y casi todas
  son pequeñas. Ajusta `timing.base-chance-per-check`.

## Limitaciones honestas

- **Esto se ha compilado contra la API, no probado en un servidor 26.3 real.** Ver "Verificado".
- **Rango de seguimiento de los Mannequin: 64 bloques** (`spigot.yml` → `entity-tracking-range.other`).
  Más lejos el cliente no los recibe. Por eso las fases lejanas de THEPROOFERIA están a 34-56
  bloques. Las siluetas (Observador, Invitado Largo) son displays: 128 por defecto.
- **Las siluetas no tienen skin**: son bloques negros con forma de jugador. Es justo lo que
  permite el negro absoluto y las proporciones del Invitado Largo. THEPROOFERIA, el Suplente,
  la Repetición y el Ausente siguen siendo Mannequin con skin real.
- **Visión nocturna**: los displays con brillo 0 se ven un poco más claros con visión nocturna.

- **Jugadores falsos en la lista TAB**: no hay API soportada (haría falta inyectar paquetes con
  PacketEvents/ProtocolLib). En su lugar: el nombre aparece en la lista de servidores del menú
  Multijugador (`PaperServerListPingEvent`, API oficial), y hay entradas/salidas falsas en el chat.
- **Mensaje que "se borra" del chat**: solo se pueden borrar mensajes firmados. Se usa la barra
  de acción (aparece y se va) como alternativa.
- **Skin de THEPROOFERIA**: `skin.mode: name` hace que el cliente descargue la skin de esa cuenta.
  Si no es premium, se verá Steve/Alex: copia la textura (base64) en `skin.value`.
- **La silueta negra** usa la textura `block/black_concrete` del propio juego aplicada al cuerpo.
  Si prefieres una skin negra concreta, usa `mode: value`.

## Verificado (y lo que no)

Compilado contra `paper-api` (caché local) + stubs de `Mannequin`/`ResolvableProfile` de los
javadocs de 26.x, con `-Xlint:all` y sin avisos. Pruebas sin servidor que pasan:

- **1.3**: transformaciones de la silueta (cabeza girando 90º sin reenviar el cuerpo, cuerpo
  girando 360º sin saltos, escala constante al girar y al andar, ojos abiertos/cerrados y delante
  de la cara, encorvado sin atravesar el suelo); columnas tocadas de la guardia (negativas, otros
  mundos, búsqueda por zona); **migración con la config real de 1.2** (textos nuevos, valores
  personalizados respetados, el Refugio retirado, ni un "hazme tp", idempotente); todas las claves
  que lee el código nuevo existen en `config.yml`.
- Anteriores: geometría de siluetas, migración de la config real de 1.0, `story.yml` (incl. 1.0),
  buscador A\* en terreno sintético (~0,6 ms por búsqueda).

- **1.3.1**: geometría de las tres formas (ninguna pieza atraviesa el suelo en ningún estado,
  patas en el suelo en reposo, plegada ≈ tamaño de animal y desplegada mucho mayor, giro de 360º
  continuo, girar la cabeza no mueve el cuerpo, ojos cerrados invisibles); migración con la config
  REAL de 1.3.0; índice del libro con enlaces a la página correcta; guardia de enlace de JOML (0
  llamadas con firma concreta; detecta el fallo del jar 1.3.0).

- **1.4.0**: geometría del Invitado Largo (3,95 bloques sin cuernos, pies en el suelo, cuello unido
  al torso y cabeza sobre el cuello, cuernos encima y curvados hacia atrás, hocico delante, girar la
  cabeza no mueve el cuerpo, giro de 360º continuo); migración con la config REAL de 1.3.1 (31
  valores, lo personalizado se respeta, idempotente); la wiki cabe en el libro (~85 de 100 páginas);
  todas las claves que lee el código existen en config.yml; guardia de JOML (0 firmas concretas).
  **Las estructuras nuevas (habitación, estatua, camino, galería) no se han podido colocar en un mundo
  real**: se han revisado a mano (apoyos de escaleras, carteles y antorchas, escalones de 3 de alto,
  túnel forrado para que el agua no se salga), pero hay que probarlas.

- **1.4.1**: el andar nuevo (los pies no se hunden ni flotan en todo el paso, el cuerpo sube y baja
  ~8 cm, sin saltos entre ticks, parado vuelve a la pose neutra y se mece un poco); el Invitado Largo
  sigue cumpliendo todas sus comprobaciones con el andar nuevo. El zumbido y la distorsión solo se
  pueden juzgar oyéndolos: **no se han oído en un servidor**.

**No probado en un servidor Paper 26.3 real** (no lo he podido ejecutar: aquí no hay servidor ni
acceso a internet, y la API 26.3 no está en tu caché de Maven, así que **sigue compilándose contra la
1.21.4**. El fallo de JOML está arreglado y vigilado, pero otro método de Bukkit que haya cambiado
entre 1.21.4 y 26.3 solo se vería en el servidor; ahora al menos saldría con su nombre en el chat y en
la consola, sin congelar nada): el aspecto en el cliente
(ojos, camuflaje, transformaciones), el movimiento y los ataques en terreno real, la detección de
bloques naturales con todos los biomas, el cambio animal→forma alta, el director con jugadores
reales y el rendimiento con muchos jugadores. Prueba en una copia del mundo primero.

Pendiente para otra versión: detección de construcciones anteriores al plugin más fina que el
margen "natural" (p. ej. un escaneo inicial opcional de regiones), más variantes para el Inquilino
dentro de casas de aldea, y ajuste de velocidades/daños tras probar en el servidor.
