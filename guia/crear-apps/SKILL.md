---
name: "crear-apps"
description: "Cómo encarar cualquier app nueva (Android, web, escritorio o lo que sea) con lo aprendido creando FreePlay: armar la base antes de las funciones, diseñar pantallas claras, apoyarse en lo que ya funciona, publicar seguro, atender reportes y mantenerla. Usar SIEMPRE que Matías quiera crear, planear, rediseñar o mejorar una app o una pantalla, arrancar un proyecto nuevo, ordenar uno que se desordenó, o cuando un usuario reporte que algo 'no anda' o 'no hace nada', aunque no nombre esta guía."
---

# Crear apps: lo que aprendimos (y que depende de nosotros)

Esta guía junta lo que salió bien y lo que costó caro creando FreePlay (celular, tele, YouTube y música sin publicidad). No habla de una tecnología en particular sino de **cómo trabajar**, para que la próxima app arranque mejor. Para lo técnico de Android/YouTube/tele, ver además la guía `android-apk-sin-publicidad`.

Lo que depende de la tienda, de Android o de YouTube no se controla; esto es lo que **sí** está en nuestras manos.

## Las 3 reglas que más pesan

1. **La base primero.** Antes de la primera función: carpetas separadas, publicación automática, actualizaciones y reporte de errores. Esta vez se agregó sobre la marcha y costó reordenar todo.
2. **Diseño fijo y único.** Lo importante no se mueve, un solo estilo en toda la app, un ícono claro por función. Se decide antes de programar.
3. **Nunca dejar al usuario sin respuesta.** Siempre "cargando", "no hay nada" o "falló + Reintentar". Los peores reportes fueron pantallas que "no hacían nada".

## Cómo trabajar con Matías

- Hablar en castellano rioplatense (voseo), corto y claro, sin palabras técnicas. Nunca en inglés.
- Si hace una **pregunta**, responder y proponer; construir cuando dice "dale / hacelo". Si dice "decidí vos", decidir y contar qué se decidió.
- Ser honesto con el estado: "compiló" no es "funciona". Decir qué se probó y qué falta probar en el equipo real.
- Ante un reporte de un usuario, actuar rápido: es la fuente más valiosa de información.
- Cuando algo se puede automatizar, elegir el ritmo justo (lo rutinario semanal, lo urgente lo traen los usuarios); no proponer vigilancias exageradas.

## 1. Antes de programar: la base

Por qué: cada cosa de esta lista se agregó tarde en FreePlay y obligó a rehacer trabajo (separar celular de tele, juntar ramas, rehacer menús).

- **Un proyecto por app.** Si hay variantes (celular / tele / web), cada una con su carpeta, su versión y su publicación. Tocar una nunca debe romper la otra.
- **Una sola rama principal** del código. Nada de ramas sueltas con cosas importantes.
- **Publicación automática**: cada cambio se compila solo; si no compila, no se publica nada. Así se puede trabajar directo sobre la versión oficial sin miedo.
- **Versiones que siempre suben** (por ejemplo, minutos desde una fecha fija), para no pisar nunca una versión con otra vieja.
- **Actualización dentro de la app**: un arreglo tiene que llegar a todos sin que hagan nada.
- **Reporte de errores fácil** (código QR, botón de compartir) con el registro de lo que pasó, la versión y el equipo. Sin esto, un "no anda" no se puede diagnosticar.

## 2. De qué depende la app

Por qué: con un motor propio (navegador + bloqueador) se peleó semanas con fallas que otro proyecto ya tenía resueltas.

- **Apoyarse en algo que ya funciona y que alguien mantiene**, en vez de construir y mantener todo.
- **Usarlo sin modificarlo por dentro** y poner lo propio en una capa aparte: así se pueden traer sus arreglos automáticamente.
- **Anotar qué versión usamos** y tener una revisión periódica (semanal) que traiga los arreglos, compile, publique si anda y avise si no.

## 3. Diseño de pantallas

Por qué: los problemas más confusos para los usuarios fueron de diseño, no de código (dos íconos parecidos, un buscador que se movía).

- **Decidir antes qué queda fijo**: buscador arriba, navegación abajo, menú en el mismo lugar en todas las pantallas. Lo que aparece (reproductor, resultados) va debajo de lo fijo, nunca lo empuja.
- **Un ícono = una función, y ninguno parecido a otro.** Dos lupas (buscar y tele) hicieron que un usuario reportara "el buscador no anda".
- **Copiar lo que la gente ya conoce** (la barra de YouTube, el botón de transmitir, los 3 puntitos). Inventar obliga a aprender.
- **Las opciones van donde se usan**, no escondidas en "Configuración".
- **Un solo estilo en toda la app**: mismos colores, mismos menús, mismos botones. Un cartel blanco de sistema en una app oscura la hace parecer otra app. Conviene armar desde el inicio un componente de menú/diálogo propio y usarlo en todos lados.
- Lugar cómodo para tocar, íconos en vez de emojis, contraste suficiente.

Antes de dar algo por "roto", preguntar **"¿qué tocaste?"**: muchas veces el problema es que la pantalla confunde.

## 4. Las tres pantallas de cada cosa

Por qué: "el canal no hace nada" era una carga lenta que, al tardar, tiraba todo lo que había llegado sin avisar.

Para cada lista o función, además de cuando sale bien, diseñar:
- **Cargando**: qué ve mientras espera.
- **Vacío**: qué dice y qué puede hacer.
- **Error**: qué pasó, en palabras simples, y un botón "Reintentar".

Y además:
- Si algo llega en partes, **mostrar lo que llegó** en vez de esperar todo.
- Lo que pide el usuario (buscar, abrir algo) **no espera atrás** de cargas de fondo.
- Tener un **plan B** cuando el servicio de afuera no responde.
- Pedir cada cosa **una sola vez** (guardar el estado); pedir en cada redibujado crea bucles.

## 5. Textos

- Pasos numerados y concretos: "1. Tocá… 2. Pegá… 3. Volvé a la app".
- Decir **dónde exactamente** está cada cosa: "Configuración → Control remoto → Añadir dispositivo".
- **Anticipar los mensajes raros de afuera**: "Si la página dice *already redeemed*, no pasa nada: ya quedó conectado".
- En el idioma y la forma de hablar de quien la usa.

## 6. Probar, publicar y atender

- **Cambios chicos y seguidos**: cada versión con algo claro para probar es fácil de arreglar si falla.
- Al publicar, contar: número de versión, qué cambió, **qué probar** y qué no se pudo probar.
- Nada se da por hecho hasta verlo andando en el equipo real, en manos de una persona.
- Ante un reporte: entender primero qué hizo la persona, pedir el reporte de errores, arreglar y publicar rápido.

## Checklist para arrancar una app nueva

1. ¿Qué variantes tiene (celular, tele, web)? → una carpeta y una publicación por cada una.
2. ¿De qué servicio o motor depende? → buscar uno mantenido por otros, usarlo sin modificar, anotar versión, revisión semanal.
3. Base: rama única, compilación y publicación automáticas, versión que sube sola, actualizador, reporte de errores.
4. Boceto de pantallas: qué queda fijo, barra de navegación, íconos (uno por función, sin parecidos), colores, menú propio.
5. Por cada pantalla: cargando / vacío / error.
6. Textos simples con pasos y lugares exactos.
7. Primera versión chica → que la pruebe una persona real → ajustar.
