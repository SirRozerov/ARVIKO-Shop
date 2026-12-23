<div align="center">

<img src="docs/img/arviko-shop.png" width="180" alt="Icono de ARVIKO Shop: la mascota empujando un carrito en órbita">

# ARVIKO Shop

<sub>Una app del proyecto <b>ARVIKO</b></sub>

**Las ofertas de tus grupos de Telegram, ordenadas y comparadas en tu teléfono.**

[![Última versión](https://img.shields.io/github/v/release/SirRozerov/ARVIKO-Shop?include_prereleases&label=versi%C3%B3n&style=flat-square&color=1BFBFD&labelColor=01020B)](../../releases/latest)
[![Descargas](https://img.shields.io/github/downloads/SirRozerov/ARVIKO-Shop/total?label=descargas&style=flat-square&color=3D8BFF&labelColor=01020B)](../../releases)
[![Licencia GPL-3.0](https://img.shields.io/badge/licencia-GPL--3.0-1BFBFD?style=flat-square&labelColor=01020B)](LICENSE)
![Android 7+](https://img.shields.io/badge/Android-7%2B-3DDC84?style=flat-square&logo=android&logoColor=white&labelColor=01020B)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white&labelColor=01020B)

[Descargas](../../releases/latest) · [Funciones](#qué-hace) · [Capturas](#capturas) · [Privacidad](#privacidad) · [Primeros pasos](#cómo-empezar) · [Preguntas frecuentes](#preguntas-frecuentes)

<br>

[![Descargar el APK](https://img.shields.io/badge/Descargar%20el%20APK-%E2%86%93-1BFBFD?style=for-the-badge&labelColor=0A6CFF)](../../releases/latest)

</div>

---

ARVIKO lee los **grupos de compraventa de Telegram** que tú elijas y convierte sus anuncios
en una lista que se puede buscar: «pollo hasta 1000 la libra», «arroz», «dólar». Te dice dónde
está más barato, cuánto cuesta por libra o por kilo y cómo se mueven los precios. **Todo pasa en
tu teléfono**: sin servidor, sin cuentas, sin publicidad.

> [!NOTE]
> ARVIKO Shop usa la API de Telegram, pero es una app independiente: no es de Telegram ni está afiliada ni respaldada por Telegram.

## Capturas

<div align="center">
<img src="docs/img/captura-buscar.jpg" width="200" alt="Buscar: filtros siempre a la vista y ofertas de arroz con su precio por libra y sus etiquetas">
<img src="docs/img/captura-tendencias.jpg" width="200" alt="Tendencias: el dólar de tus grupos con su gráfica de los últimos días">
<img src="docs/img/captura-lista.jpg" width="200" alt="Lista de la compra por grupo, con la moneda de cada precio y el total">
<img src="docs/img/captura-foto.jpg" width="200" alt="La foto de la lista para compartir, sin vendedores, grupos ni teléfonos">
<img src="docs/img/captura-ajustes.jpg" width="200" alt="Ajustes de ARVIKO Shop 0.24.0">

<sub>Buscar · Tendencias · Lista de la compra · Foto para compartir · Ajustes. Capturas de ARVIKO Shop 0.24.0: <b>imágenes ilustrativas con datos inventados</b> (grupos, precios y tasas de ejemplo).</sub>
</div>

## Conoce a ARVIKO

La mascota del proyecto te acompaña dentro de la app:

<div align="center">
<img src="docs/img/mascota-buscar.gif" width="120" alt="ARVIKO busca con su lupa">
<img src="docs/img/mascota-leer.gif" width="120" alt="ARVIKO baila mientras lee tus grupos">
<img src="docs/img/mascota-lista.gif" width="120" alt="ARVIKO empuja el carrito">
<img src="docs/img/mascota-vacio.gif" width="120" alt="ARVIKO duerme">

<sub>Busca contigo · baila mientras lee tus grupos · te acompaña a comprar · duerme cuando no hay nada</sub>
</div>

## Qué hace

<table>
<tr>
<td width="50%" valign="top">

**🔎 Busca y compara**<br>
Escribe como hablas: «aceite hasta 1000», «huevos». Ve cada anuncio una sola vez, lo más
barato y lo más reciente primero.

</td>
<td width="50%" valign="top">

**⚖️ Precio de verdad**<br>
Calcula el precio por libra, kilo, litro o unidad, para comparar el paquete de 10 lb con el
de 5 kg.

</td>
</tr>
<tr>
<td valign="top">

**🔔 Alertas**<br>
Guarda una búsqueda y toca la campana: te avisa cuando aparece una oferta nueva que
coincide, o cuando un precio baja de lo que quieres.

</td>
<td valign="top">

**📈 Tendencias**<br>
La tasa de hoy del dólar, el euro y el MLC en tus grupos, y si suben o bajan la comida,
las bebidas y el combustible.

</td>
</tr>
<tr>
<td valign="top">

**🛒 Lista de la compra**<br>
Añade ofertas con un toque, ve el total estimado y compártela. Si el anuncio se borra o se
agota, te lo dice.

</td>
<td valign="top">

**🔒 Privada y protegida**<br>
Base de datos cifrada, PIN o huella, copia de seguridad con contraseña. Nunca guarda quién
publicó ni sus teléfonos.

</td>
</tr>
</table>

También entiende los anuncios informales («Huevos x 30 a 2700», «domicilio incluido a partir de
2»), muestra el domicilio y la forma de pago, separa por ciudades y avisa de los medicamentos y
de los precios sospechosos.

## Cómo empezar

1. **Descarga** el APK de la última versión en [Releases](../../releases) e instálalo
   (Android te pedirá permitir instalar apps de esta fuente).
2. **Conecta Telegram** desde la pestaña Importar: solo tu número y el código que te llega a Telegram.
   ARVIKO usa su propia clave de app; si prefieres usar las tuyas, un asistente te guía en
   my.telegram.org (Ajustes → Telegram → Opciones avanzadas).
3. **Elige tus grupos** de compraventa y pulsa «Leer». La primera vez lee las últimas 2 semanas (con «Leer más antiguo» puedes ir más atrás);
   después, solo lo nuevo, y se pone al día solo al abrir la app.

> ℹ️ Necesitas un teléfono con Android 7 o superior. Funciona en procesadores de 32 y de 64 bits (desde la 0.22).

## Privacidad

- **Sin servidor.** Tus grupos, ofertas y listas se guardan cifrados en tu teléfono y no se envían a nadie.
- **Solo lectura.** ARVIKO no envía mensajes y no lee chats privados, canales ni grupos que protegen su contenido. El anuncio que abres en detalle cuenta como visto en Telegram, igual que en cualquier app de Telegram.
- **Sin datos de personas.** No guarda quién publica; borra teléfonos, menciones, correos y enlaces.
- **Sin rastreo.** Sin anuncios, sin analítica, sin inteligencia artificial sobre tus mensajes.
- **Internet**, solo para Telegram y para GitHub: al pulsar «Buscar actualizaciones» y una consulta de versión nueva cada 6 horas como mucho (se apaga en Ajustes → Acerca de). Sin datos tuyos.

Detalles en el [aviso de privacidad](docs/AVISO_PRIVACIDAD.md).

**¿El APK es el original?** Todas las versiones de ARVIKO van firmadas con la misma llave. La huella
SHA-256 del certificado de firma es:

`d9:58:dd:fb:07:c9:67:17:eb:99:77:bd:4c:b7:7f:1b:d8:e4:5a:6d:4f:61:fd:89:7f:93:91:4f:6c:97:0d:38`

Puedes comprobarla con `apksigner verify --print-certs ARVIKO-Shop-X.Y.Z.apk`. Android no deja
instalar una actualización encima si la firma no coincide.

## Preguntas frecuentes

<details>
<summary><b>¿Tengo que crear mis propias claves de Telegram?</b></summary>

No. ARVIKO trae su propia clave de app y basta con tu número y el código. Si prefieres no depender
de ella, o si Telegram la deja de aceptar, puedes poner tus propias claves: el asistente abre
my.telegram.org dentro de ARVIKO, te guía paso a paso y tú pegas las claves.
</details>

<details>
<summary><b>¿ARVIKO puede escribir en mis grupos o ver mis chats?</b></summary>

No. Solo lee los grupos que eliges. No tiene ninguna función para enviar mensajes.
</details>

<details>
<summary><b>¿Qué pasa si olvido el PIN o la contraseña de la copia?</b></summary>

No se pueden recuperar: es lo que protege tus datos. Con el PIN olvidado hay que borrar los datos
de la app; la copia sin su contraseña no se puede abrir.
</details>

<details>
<summary><b>¿Por qué algún precio sale mal?</b></summary>

Los anuncios se escriben de mil maneras y el lector no acierta siempre. Toca la oferta y pulsa
«Esto está mal»: se oculta y ayuda a mejorar el lector.
</details>

## Colaborar

¿Encontraste un error o tienes una idea? Abre una [incidencia](../../issues).
La guía para desarrolladores está en [CONTRIBUTING.md](CONTRIBUTING.md).

## Síguenos

Novedades del proyecto ARVIKO:

- 🌐 Página web: [arviko-app.github.io](https://arviko-app.github.io/)
- 📷 Instagram: [@arviko.app](https://www.instagram.com/arviko.app)
- 💬 Canal de WhatsApp: [ARVIKO](https://whatsapp.com/channel/0029Vb9UwaRF6sn1kFGo6n2e)

## Aviso sobre Telegram

ARVIKO Shop se conecta con la API oficial de Telegram (con la biblioteca TDLib) solo para **leer** los
grupos que eliges. No es una app de Telegram ni está afiliada, patrocinada ni respaldada por Telegram,
y no usa su nombre ni su logo como marca. Para usarla necesitas tu propia cuenta de Telegram.

## Licencia

ARVIKO es software libre bajo la **GPL-3.0**: puedes usarlo, estudiarlo, compartirlo y
modificarlo, y las versiones modificadas que se distribuyan deben seguir siendo libres.
Se ofrece **sin ninguna garantía**. Texto completo en [LICENSE](LICENSE).

Los componentes de terceros conservan su propia licencia: **TDLib** (conexión con Telegram) usa la
**Boost Software License 1.0**, SQLCipher una licencia tipo BSD y AndroidX/Kotlin la Apache 2.0, entre otros.
Lista completa y avisos en [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

<div align="center">
<sub>Copyright © 2026 <a href="https://github.com/SirRozerov">SirRozerov</a>. El nombre «ARVIKO» y su logo no están cubiertos por la licencia.</sub>
</div>
