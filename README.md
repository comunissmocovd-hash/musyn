# Idea Musical

Libreta de ideas musicales para Android: melodía en clave de sol o de fa, acordes en cifrado americano que **suenan** junto a la melodía, y letra bajo las notas. Funciona sin conexión, sin cuenta y sin nube.

## Estado: fase 1 y prueba de sonido

- Lista de ideas: crear, abrir, renombrar, duplicar y borrar. Se guarda solo, en un archivo JSON por idea.
- Pentagrama (fuente Bravura) con clave de sol o de fa, armadura, compás, líneas adicionales, alteraciones, plicas, banderines, puntillos y silencios.
- Duraciones de redonda a fusa, con puntillo y doble puntillo.
- Entrada de notas:
  - Toque en el pentagrama.
  - Mantener pulsado y deslizar para ver la nota antes de soltarla.
  - Botones Do–Si, que eligen la octava más cercana a la nota anterior.
- Edición: seleccionar, ♯/♭/♮, subir o bajar un grado o una octava, cambiar la duración, borrar, deshacer y rehacer.
- Acordes en cifrado americano. El analizador acepta tríadas, sus, 6, 6/9, séptimas, 9, 11, 13, alteraciones (b5, #5, b9, #9, #11, b13), add, no3/no5, alt, inversiones con barra y N.C. En cada acorde se elige entre sonar con todas sus notas o en versión reducida.
- Letra: una sílaba por nota, o pegar el texto completo y repartirlo.
- Reproducción por MIDI con el sintetizador integrado de Android:
  - Melodía, acordes y bajo, cada uno con instrumento y volumen propios.
  - Acompañamiento: mantenido, por pulso, arpegio, vals o polka.
  - Tempo regulable, resaltado de la nota que suena y reproducción desde la nota seleccionada.
- Nombres de nota Do-Re-Mi o C-D-E (en el menú).

Siguientes fases: grupos irregulares, ligaduras y barras de corcheas (fase 3); transposición (fase 4); exportar a MusicXML, ABC, JSON y PNG (fase 5).

## Compilar

**Con GitHub Actions:** cada push a `main` compila el APK. Se descarga desde la pestaña *Releases* (`IdeaMusical-N.apk`) o en *Actions → artefactos*.

**En local:** abrir con Android Studio, o ejecutar `./gradlew assembleDebug` (necesita JDK 17 y el SDK de Android). El APK sale en `app/build/outputs/apk/debug/`.

## Firma

`app/idea-musical.keystore` es una clave fija del proyecto. Sirve para que cada APK nuevo se instale encima del anterior sin perder las ideas. Está en el repositorio por comodidad. Si algún día publicas la app, crea una clave privada y guárdala como secreto de GitHub.

## Licencias

La fuente Bravura es © Steinberg Media Technologies GmbH y se distribuye bajo la SIL Open Font License 1.1 (ver `BRAVURA-OFL.txt`).
