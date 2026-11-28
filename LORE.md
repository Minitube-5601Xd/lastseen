# LASTSEEN — El último registro (biblia para el admin, CON SPOILERS)

Canon de la **1.5 (beta)**. La novela está en `src/main/resources/lore/el-ultimo-registro.txt`. Ese archivo
es la fuente única:
- del libro del juego (`/lastseen story`, 5 tomos);
- de **todos los documentos que se encuentran en el mundo** (salen de su Archivo);
- del PDF (`tools/make_pdf.py`).

Lo que lees en un cofre es exactamente lo que dice el PDF. Para corregir algo sin recompilar, copia el
archivo a `plugins/LASTSEEN/lore/` y usa `/lastseen reload`.

En el texto, las voces se escriben así:
- `>chat [nombre] texto`: el chat del juego;
- `>msg Nombre | texto`: mensajes de fuera del juego;
- `>tel QUIÉN | texto`: llamada.

Cada tipo tiene su estilo en el libro y en el PDF.

## 0. Ficción y personas reales

- Abel, la desaparición, **la otra abertura**, las llamadas, el recorte y todos los documentos son
  inventados.
- **Los lugares son reales** (1.4.3): La Barrera (Valsequillo), el Barranco de San Miguel, sus bancales y
  caminos, el Barranquillo de las Hoyas y la mina de agua de Los Llanetes, con la boca tapiada, la
  fecha 14-4-1914 en el dintel y la «campana» del barranquillo. Lo que la historia cuenta que pasó allí
  no pasó, y «la otra abertura» no existe.
- La novela y el aviso dicen claramente que las minas son privadas y peligrosas y que no hay que entrar.
- Las coordenadas «geográficas» están tachadas a propósito (`27.9## N 15.4## O`). El juego nunca
  manda a nadie a la mina.
- La criatura toma prestado el nombre de las tibicenas, pero es una invención.
- **El periódico:** el recorte es de Canarias7, pero la noticia es inventada (Canarias7 nunca la publicó).
  Lo dice el aviso de ficción del libro, del PDF y de la config.
- **El reparto** usa nombres reales con consentimiento (`lore.cast.*`). El THEPROOFERIA real nunca ve
  su figura.
- **La voz de la tibicena** (1.4.3) solo usa nombres de gente **desconectada**, Abel o él. Nunca pone
  palabras en el chat a alguien que está jugando. (La única excepción, en 1.5: al fondo de la otra
  abertura, tu propio nombre, y solo en tu pantalla.)

## 1. Cronología

| Fecha | Qué pasa |
|---|---|
| sept. 2016 | Abre el servidor. Las normas del spawn (la 7, de MarranoRajoy). |
| 28/09 | Abel empieza el camino. |
| 30/09 | Juan Manuel le ayuda. |
| octubre | Juan Manuel le pone una lámpara a Abel. |
| finales de octubre | Primera vez que Juan Manuel ve la figura en el servidor. |
| 08/11 18:41 | La figura mira la puerta de Abel. Juan Manuel hace la captura `2016-11-08_18.41.22.png`. |
| 10/11 | Devercly la ve desde una cueva: «algo alto en el borde». |
| 12/11 | Abel y Juan Manuel miran el bosque desde la terraza. |
| 15/11 | Juan Manuel le cuenta lo de Los Llanetes. |
| sábado 19/11 | Quedan en la parada de La Barrera. Bajan entre bancales al Barranco de San Miguel, pasan por la boca tapiada (14-4-1914) y suben al Barranquillo de las Hoyas, hasta la campana. Foto con flash `DSC_0119`. La voz: «Abel, ven». Juan Manuel suelta el brazo de Abel y huye. |
| 19/11, 20:07 | Juan Manuel llama al 112 desde la carretera: «Su voz.» «Nada. No oí nada.» |
| 19/11, 20:31 | Llamada entrante desde el teléfono de Abel: 41 segundos, nadie habla, agua de fondo. El teléfono nunca apareció. |
| 19/11, 23:15 | La madre de Abel llama a la Guardia Civil. |
| 2026 | Ale, que es de Valsequillo, reconoce el barranquillo en la foto. Su abuelo: «no vayas». La copla del perro de San Miguel. |
| 20/11 | Empieza la búsqueda. La foto de la otra abertura: «Volvió conmigo.» |
| 21/11 | El recorte del periódico. |
| 21-22/11 | Juan Manuel arregla el camino y excava la habitación de abajo. |
| 26/11 | Construye la galería de memoria. |
| diciembre | La estatua de la loma, sin terminar. Va hasta la puerta de Abel y no entra. Abandono. |
| 4 oct. 2026 | Dani encuentra el pendrive (ASIR — MINECRAFT — 2016). |
| oct.-nov. 2026 | La recuperación: el puesto, los refugios, la galería, la placa y la posición de Abel. |
| 26/11/2026, 23:58 | La última sesión. Ale pulsa F2. |

**Lo que no se sabe** (nunca se resuelve):
- si Abel murió;
- qué es la criatura;
- qué volvió con Juan Manuel;
- por qué el mundo guarda la última posición de Abel sin salida.

## 2. Las presencias (menos, y más tibicena)

| Presencia | Papel |
|---|---|
| THEPROOFERIA | El que conserva. En la caza lleva su skin con la cara borrada. |
| Tibicena | La presencia original. Mide 3,95 bloques, delgada, con hocico, cuernos y cola. Casi siempre de lejos. La voz. Rara vez, la variante que se gira y viene (desde la etapa 3, 10 %): es la única puerta a la tibicena curiosa. |
| Watcher | **Casi siempre detrás de un tronco**, asomado a medias. También de lejos, junto a un árbol. |
| Absent | La posición vacía. **Incluye la Repetición** (tú, a lo lejos, repitiendo tu camino; `absent.rerun-weight`). |
| Last Resident | Los que se quedaron. **Incluye al Inquilino** (alguien dentro de una casa abandonada; `last-resident.tenant-share`). |
| Stand-In | Copias imperfectas de jugadores. |
| Below-Ones | Lo que se confunde con la piedra. |
| Borrowed | Animales que no lo son. **Más raros** (peso 0,5 y beats del director bajados). |

## 3. Lugares

Todos los lugares usan BuildGuard y quedan en el registro (se deshacen con `cleanup`). Las casas
salen antes y con más facilidad (etapa 2).

| Tipo | Qué es | Prueba |
|---|---|---|
| `prooferia-house` | Casa de Juan Manuel: cartel THEPROOFERIA, la ampliación sin terminar y la habitación de abajo bajo el horno. Allí están los carteles, el de espaldas en el suelo (agáchate: **ABEL NO SALIÓ**), el barril y el último cofre (capturas, DSC_0119, **la cámara**). | `test house` |
| `abel-path` | Casa de Abel (base de piedra, madera, terraza con flores, ventana, la lámpara de Juanma, cama, atril) + el camino de puerta a puerta. Si un trozo del camino no se puede poner, se salta ese trozo, no todo. A veces tiene dos bloques de ancho. | `test path` |
| `abel-statue` | **La estatua rediseñada** en una loma: piernas que doblan hacia atrás, brazo demasiado largo, hocico, dos cuernos, cola. Sin terminar, con su pilar de tierra. | `test statue` |
| `abel-gallery` | Galería de memoria (la mina de Los Llanetes, de memoria): **[1.5]** boca de mampostería con arco de medio punto y la fecha 14-4-1914 encima, atarjea hasta un estanque pequeño, respiradero con reja que sube a la loma. LOS LLANETES / de memoria / no es la real. El agua llega hasta la escalera. Al final, «la otra abertura estaba aquí», el cofre con la foto del 20-11 y, detrás, la placa. | `test gallery` |
| `abel-dungeon` | **[1.5] La otra abertura** (ver §6b). Solo existe mientras alguien está dentro. | `test dungeon` |
| `investigation` | El puesto de 2026: NO ROMPER NADA. | `test post` |
| `devercly-shelter` | Refugios (hasta 3). | `test shelter` |

## 4. Documentos (los números son los del Archivo de la novela)

| Doc | Dónde |
|---|---|
| 01 Normas | cofre del puesto |
| 02 El camino | cofre de Abel |
| 03 Chat de octubre | ampliación de Juanma |
| 04 Captura (mapa ×2) | último cofre de abajo |
| 05 Los Llanetes (con coordenadas tachadas) | barril de abajo |
| 06 La búsqueda | atril del puesto |
| 07 Lo que recuerdo (**una sola versión**) | barril de abajo |
| 08 Carteles | habitación de abajo |
| 09 last_position | cofre del puesto; se abre solo en la etapa 5 |
| 10 Foto 20-11 (mapa) | cofre de la galería |
| 11 La tibicena | barril de abajo |
| 12 Para cuando vuelvas | atril de Abel |
| 13 Cuaderno de Devercly | primer refugio |
| 14 Carteles de la galería | galería |
| 15 DSC_0119 (mapa) | último cofre de abajo |
| 16 **La llamada** (20:07) y la de las 20:31 | cofre del puesto |
| 17 El recorte | ampliación de Juanma |
| 18 El diario del atril (crece con la etapa) | atril de su casa |
| 19 **El móvil de Abel** (1.5): 19/11 20:31, 3 % de batería, la llamada de 41 s y dos borradores sin enviar («estoy dentro / te oigo fuera / por que no entras» y «no eres tu») | cofre medio hundido de la otra abertura |

**El cuaderno (1.5):** cada documento que un jugador encuentra se apunta en SU cuaderno
(`/lastseen cuaderno`): lo que no ha encontrado no aparece. Son los mismos textos que el PDF.

Ya no hay versiones extendidas ni copias repetidas: se han quitado las «coordenadas (2)», la
«segunda copia» como libro, las notas de recuperación y el last_position doble. La «segunda copia»
sigue en la novela (capítulo «La segunda copia»), pero no como libro.

Además, hay dos libros que no salen en el Archivo porque cambian:
- **«sin título»**: «Si encuentras esto, no cambies nada.»
- **«cosas»**: lo que le falta (las ofrendas).

## 5. Pistas por etapa

Igual que 1.4.2. La etapa 4 añade la llamada: un tono de teléfono y «20:07 · (once segundos sin respuesta)».

## 6. El que mantiene, la cámara y EL FINAL (1.4.3)

- **El camino se arregla solo:** al amanecer vuelven las antorchas rotas del camino y las flores de
  la entrada de Abel. Solo si el hueco sigue vacío (`keeper.repair-path`).
- **La casa de Abel cambia con las etapas:**
  - hasta la 4, la lámpara está encendida;
  - desde la 5, en su sitio hay una vela apagada;
  - en la 6, la puerta está abierta.
- **La cámara compacta:** está en el último cofre de abajo (o con `/lastseen test camera`).
  - **Funcionamiento:** al hacer clic derecho, el servidor dibuja una foto real de lo que tienes
    delante: unos 70°, luz del cielo y antorchas, niebla y fecha naranja. La entrega como mapa.
  - **Cuerpos (1.4.4):** salen jugadores, animales, monstruos y las figuras, estas tal cual están en ese
    momento. La cámara ve lo que hay: también una figura que solo le están enseñando a otro jugador.
  - **La figura:** a veces sale en la foto aunque no esté en el mundo, tapada correctamente por los
    árboles que tenga delante. Es más probable de noche, en etapas altas y cerca de los sitios de la
    historia. Nunca sale en dos fotos seguidas.
  - **Dónde se guardan:** en `plugins/LASTSEEN/photos/`.
- **EL FINAL:** ocurre una vez por mundo, en la etapa 6, de noche, con alguien a ≤80 bloques de las
  casas. También se puede lanzar con `/lastseen finale confirm`. Pasa esto, en orden:
  1. las antorchas del camino se apagan una a una, de la puerta de Juan Manuel a la de Abel;
  2. la puerta de Abel se abre;
  3. la placa de la galería hace clic sola;
  4. sale `[LASTSEEN] last_position updated: Abel`;
  5. después, `[LASTSEEN] World saved successfully.`

  Desde entonces **la tibicena no vuelve a aparecer**. El silencio es el final.

## 6b. La otra abertura (1.5)

Una vez por servidor, en la etapa 5+, la placa del hueco sellado hace clic bajo el pie de alguien y
el suelo se abre:
1. un pozo con escalera de mano hasta el agua;
2. un túnel de mampostería de 2 de ancho, agua por las rodillas, ninguna luz (oscuridad, goteo, agua);
3. el cartel «A. / por aquí» y, más adentro, «no es / su voz»;
4. voces en el chat: Abel dice tu nombre; luego alguien **desconectado** dice «estoy aqui»; Abel:
   «por que no entras»; y THEPROOFERIA, la única vez que avisa: «no entres»;
5. el cofre medio hundido: el **Documento 19** y «su linterna» (apagada);
6. al fondo, la sala: la Tibicena agachada de cara a la pared, con los ojos cerrados. Gira la cabeza
   muy despacio, abre los ojos, y en el chat aparece **tu propio nombre** diciendo «ven» (solo lo ves tú). Negro.
7. Ya no está. Si el final no había ocurrido, empieza.

Cuando no queda nadie dentro, la abertura se deshace sola (la placa vuelve a su sitio). «Nadie volvió
a pisar la placa». No hay segunda vez.

## 6c. Lo que cambia en 1.5

- **Menos texto, más cosas que se ven:** puertas y cofres que se abren solos delante de ti, un solo
  parpadeo negro, un trozo del mundo corrupto (solo para ti), y **visitas a tu casa** mientras estás
  lejos (la puerta abierta, una antorcha cambiada, «pan» en un cofre: «el que me dejó.»).
- **Solo uno lo ve:** la Tibicena puede aparecer donde dos jugadores la verían, pero solo para uno.
  La cámara sí la ve: la foto es la prueba, y en un marco la ve todo el mundo.
- **Se les puede pegar.** THEPROOFERIA y los Below-Ones hostiles no mueren: se rompen y vuelven.
  THEPROOFERIA vuelve un poco más rápido cada vez. La Tibicena sigue sin ser inofensiva.
- **THEPROOFERIA ya no huye** al amanecer ni cuando te acercas. De día solo caza si le provocaste.
- **Los Prestados** solo se transforman cerca (≤20 bloques).

## 7. Coherencia (1.4.3)

- Fechas revisadas: el pendrive aparece en octubre de 2026, no el mismo día de la última sesión.
- La foto del 20-11 se encuentra una sola vez (en la galería). Antes salía dos veces en la novela.
- La estatua está fuera, en la loma. En la habitación de abajo ya no hay bloques oscuros en el suelo.
- La casa de Abel no tiene almacén a medias: la casa sin terminar es la de Juan Manuel.

## 8. Secreto: «Una visita agradable» (1.4.3: la tibicena curiosa) — NO lo cuentes en el servidor

La Tibicena nunca deja de ser peligrosa. Pero si en vez de huir **le saludas**, a veces habla.

### Cómo se desbloquea

- **Solo mientras se da la vuelta.** La tibicena que viene a por ti (variante hostil) solo empieza a
  girarse cuando estás a ≤30 bloques (`hostile.turn-distance`). Primero deja de mirarte y después
  gira el cuerpo entero, despacio. **En ese momento**, si le saludas, se para a medio giro, ladea la
  cabeza y se queda curiosa. Hay dos formas de saludarle:
  - agacharte **tres veces seguidas** mirándole;
  - escribir «hola» / «buenas» / «hey» / «guapo» / «ey» en el chat.

  Si está a más de 10 bloques, viene despacio hasta ti.
- **Si no haces nada**, cuando termina de girarse se queda quieta un momento con los ojos encendidos
  y viene. Viene en el acto si estás a menos de 10 bloques o llevas un arma.
- **Las apariciones de lejos no se dejan saludar.** La que te mira desde el borde del bosque y deja de
  estar cuando te acercas solo mira.
- **Si le pegas**, esa noche no se deja (antes era para siempre).
- Con `debug: true`, al admin le sale en la barra de acción por qué no ha funcionado un saludo
  (lejos, ya girada, arma…).

### La atención

La atención va de 0 a 10. Es oculta y se guarda por jugador.
- **Sube:**
  - una conversación que acaba bien: +1 (máximo una por día del mundo);
  - la primera vez que dejas que te acaricie hasta el final: +2.
- **Baja:**
  - pegarle: -3;
  - sacar un arma: -1;
  - decirle que no pase: -1.

Lo que desbloquea cada nivel:

| Atención | Qué pasa |
|---|---|
| 3+ | Más preguntas. Te deja acariciarle. |
| 5+ | Ramas nuevas («¿Me has echado de menos?» → «Te vi ayer.»). |
| 6+ | «¿Conocías a Abel?» → «Le llamé.» «Con la voz de otro.» |
| 7+ | La rama directa: «Eres muy grande.», «¿Te gusta que te toque?», «Tienes la cola muy larga.» (la mueve una vez), «¿Alguna vez has estado cerca de alguien así?», «Me gusta cómo me miras.» |
| 9+ | Viene a tu casa. |
| 10 | Con 3+ sesiones de caricias: «¿Quieres quedarte un rato?» |

### Caricias (revisado)

El fallo de antes: el clic derecho nunca contaba. El manejador miraba el modo con el que se *creó* la
conversación (siempre «hablar»), no el modo actual. Además, los corazones eran diminutos.

Ahora:
- **Cuenta cualquier gesto a su alcance (4,5 bloques) mirándole la cabeza:**
  - clic derecho sobre él o al aire;
  - agacharte;
  - un clic izquierdo suave. El primero recibe «Despacio.»; el segundo es un golpe.
- Mantener el clic derecho repite la caricia.
- Cada caricia da un corazón grande (texto) y el corazón de vainilla de criar animales.
- Si está lejos, se acerca agachado.

La escena, en orden:
- Baja la cabeza, **pero no del todo**.
- El pelaje es más áspero de lo que esperabas.
- Cierra los ojos y suena algo grave que no es del todo un ronroneo.
- Uno de los corazones se queda flotando de más y se deforma.
- Si mantienes el gesto, empuja la cabeza contra tu mano: «…Más.»
- «Tu mano es… caliente.»
- Si sigues agachado, olfatea cerca de tu cara: «Hueles… diferente cuando estás así.»

Lo que te deja tocar depende de la atención:
- **0-5:** la cabeza.
- **6-7:** detrás de las orejas (y mueve la cola una vez).
- **8:** el cuello y los hombros («Aquí también.»).
- **9-10:** el pecho y el costado («No… pares.»).

Al final: «Por favor.» → logro **A GOOD BOY** (solo lo ves tú: «Que nadie se entere.») → «Nadie se queda.»

### De noche (atención alta)

- Agachado junto a un árbol: levanta la cabeza: «Caricias.»
- **Detrás de ti** (atención 7+): «Estabas solo.» «Ya no.»
- **La visita** (9+): «¿Puedo pasar?». Dentro se queda en una esquina, demasiado alto. Allí los corazones
  duran más. Antes de irse mira tu cama: «Aquí hueles más fuerte.» Logro **A FRIENDLY VISIT**.
- **Quedarse un rato** (10):
  - Se sienta torpemente. Siéntate a su lado (agachado).
  - Al rato dice: «Si te quedas… no te haré daño.» «Esta noche.» Logro **ESTA NOCHE**.
  - Se va cuando te levantas. Nunca se queda hasta el amanecer.

### Reglas que no se rompen

- Un arma en la mano o un golpe de verdad lo acaban todo: «No.», ojos rojos y persecución real después.
- Nunca es del todo inofensivo.
- **1.5:** mientras espera tu respuesta hace cosas (ladea la cabeza, olisquea, parpadea demasiado
  despacio, cruje al cambiar de pierna, la cola una vez); las respuestas cambian («Te miro, ¿no?» /
  «Te estoy mirando.» / «…Sí.»); preguntas nuevas: «¿Tienes frío?», «¿Qué comes?» («…Pan no.»),
  «¿Duermes?», «¿Por qué yo?», «¿Te da miedo algo?» («Las puertas.»), «¿Puedo abrazarte?» (7+:
  «No sé cómo se hace.» → «Así.» → «…Otra vez.»), «Hueles a tierra mojada.» (8+), «¿Me protegerías?»
  (9+: «De todo.» «Menos de mí.»). El saludo cambia si llueve o es de noche.

### Pruebas

`/lastseen test tibicena-hostile` (acércate a <30 y salúdale mientras gira), `test friendly`, `test waiting`, `test visit`, `test company`.
