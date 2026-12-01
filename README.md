# Musyn

Libreta de ideas musicales para Android: melodía en clave de sol o de fa, acordes en cifrado americano que **suenan** junto a la melodía, y letra bajo las notas. Funciona sin conexión, sin cuenta y sin nube.

## Funciones

**Escribir**
- Clave de sol o de fa, o doble pentagrama de piano con notas independientes.
- Notas simultáneas: con una nota seleccionada, toca encima o debajo en su columna.
- Ritmo:
  - Duraciones de redonda a fusa, con puntillo y doble puntillo.
  - Grupos irregulares (cualquier N:M) y ligaduras de prolongación y de expresión.
- Compás:
  - Simple, compuesto o de amalgama (agrupación editable).
  - Anacrusa y cambios de compás a mitad de la idea.
- Tonalidades mayores, menores y modales (dórico, frigio, lidio, mixolidio, locrio).

**Expresión y estructura**
- Dinámicas (ppp…fff, sfz, fp), reguladores y articulaciones (staccato, acento, tenuto, marcato, calderón).
- Repeticiones con casillas, Segno, Coda, «a la Coda», Fine, D.C. y D.S.
- Secciones con nombre, letras de ensayo y notas de texto. Navegador de secciones, con escucha de cada una.
- Cambios de tempo, rit., accel. y a tempo.

**Armonía**
- Cifrado americano completo, cada acorde con sonido completo o reducido.
- Análisis en grados y funciones (dominantes secundarias, préstamos, sustitutos).
- Rearmonización sugerida, para escuchar y aplicar.
- Diagramas de guitarra, ukelele y piano.
- Notas coloreadas según el acorde: nota del acorde, tensión o nota ajena.
- Segunda voz automática.

**Herramientas**
- Sobre un fragmento: inversión, retrogradación, aumentación, disminución, secuencias y repetición.
- Cambio de modo.
- Transposición.
- Partitura para instrumentos transpositores (Si♭, Mi♭, Fa, La).
- Aviso de tesitura.

**Sonido**
- Banco SoundFont propio (GeneralUser GS) con sintetizador integrado.
- Instrumentos: piano, flauta, pad, violín, guitarra, chelo, trompeta, voz, órgano, contrabajo y bajo eléctrico.
- Acompañamientos:
  - Básicos: mantenido, por pulso, arpegio, corcheas, vals, polka.
  - De estilo: bossa nova, son, tango, rumba, bulería, soleá.
- Batería en 12 estilos y bajo fundamental, alternado o walking.
- Disposición cerrada o drop 2, swing y humanización.
- La reproducción respeta las repeticiones, los saltos, el tempo, los calderones y las dinámicas.

**Exportar**
- PNG, MusicXML, ABC, texto, MIDI y JSON (también se importa).

## Compilar

**Con GitHub Actions:** cada push a `main` compila el APK. Se descarga desde la pestaña *Releases* (`Musyn-N.apk`) o en *Actions → artefactos*.

**En local:** abrir con Android Studio, o ejecutar `./gradlew assembleDebug` (necesita JDK 17 y el SDK de Android). El APK sale en `app/build/outputs/apk/debug/`.

## Firma

`app/idea-musical.keystore` es una clave fija del proyecto. Sirve para que cada APK nuevo se instale encima del anterior sin perder las ideas. Está en el repositorio por comodidad. Si algún día publicas la app, crea una clave privada y guárdala como secreto de GitHub.

## Licencias

El banco de sonidos sale de GeneralUser GS (© S. Christian Collins, licencia libre de uso; ver `GENERALUSER-GS-LICENSE.txt`). `tools/sf2_extract.py` extrae los instrumentos que usa la app.

La fuente Bravura es © Steinberg Media Technologies GmbH y se distribuye bajo la SIL Open Font License 1.1 (ver `BRAVURA-OFL.txt`).
