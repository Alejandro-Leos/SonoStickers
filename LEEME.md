# SonoSticker

Tu app propia de stickers de WhatsApp con audio. Diseño estilo iOS, con modo claro y oscuro.

## Qué hace
- Elegir un video (o compartirlo desde otra app hacia SonoSticker).
- Recortar un tramo de 0,5 a 9,8 s y previsualizarlo en bucle.
- Formato 1:1 recortado o 9:16 completo (sobre lienzo 512x512).
- Con audio o sin audio. El audio sale del mismo tramo del video.
- Sticker WebP animado de 512x512 y máximo 500 KB (baja FPS y calidad solo si hace falta).
- Packs de hasta 30 stickers, vista previa, tocar para oír, mantener para borrar.
- Botón "Añadir a WhatsApp".
- Pestaña **Creados** con todos tus stickers, del más nuevo al más viejo.
- Antes de guardar, la app comprueba cada sticker con el decodificador del teléfono; si falla, muestra el motivo exacto.

## Cómo compilarlo en GitHub (sin instalar nada)
1. Crea un repositorio nuevo en github.com (privado está bien).
2. Sube todo el contenido de esta carpeta. En la web: "Add file" > "Upload files" y arrastra las carpetas `app`, y los archivos sueltos.
3. La carpeta `.github` es oculta y la web a veces no la sube: crea el archivo a mano con
   "Add file" > "Create new file", escribe como nombre `.github/workflows/build.yml` y pega el contenido de ese archivo.
4. Ve a la pestaña **Actions**. La compilación arranca sola (unos 3 a 5 minutos).
5. Entra en la ejecución terminada y abajo, en **Artifacts**, descarga `SonoSticker-debug`. Dentro está `app-debug.apk`.
6. Instálalo en el móvil (permite instalar de orígenes desconocidos).

Si la compilación falla, abre el paso rojo, copia las últimas líneas del error y envíamelas.

## Notas
- Necesita Android 10 o superior y WhatsApp con soporte de stickers con sonido.
- TikTok e Instagram suelen compartir un enlace, no el video. Guarda el video en la galería y compártelo desde ahí hacia SonoSticker.
