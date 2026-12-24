# From a Figma design to a running app

In about 20 minutes you import a design, connect it to a server, and use it in an app that knows nothing about its screens. You need JDK 17
or later and this repository. You do not need Figma, because the design is included.

The finished code is in [`sample-shop`](../sample-shop/src/main/kotlin/shop): a [server](../sample-shop/src/main/kotlin/shop/Server.kt) with
an ordinary API and the dashboard, and an [app](../sample-shop/src/main/kotlin/shop/App.kt) of about 30 lines. A
[test](../sample-shop/src/test/kotlin/shop/TutorialTest.kt) follows these steps, so they keep working.

## 1. Start the server and the app

```bash
./gradlew :sample-shop:server
```
The first start builds the dashboard's editor, which takes a few minutes. Wait until it prints an address. Then start the app in a second
terminal:
```bash
./gradlew :sample-shop:run
```
It says **Nothing here yet**. Leave it open. Everything below appears in it by itself.

## 2. Import the design

1. Open the dashboard at <http://localhost:8070/weft/>.
2. Press **Import from Figma**, choose the file [`figma-plugin/example.weft.json`](../figma-plugin/example.weft.json), and press
   **Import as drafts**.

You now have three drafts: `sign-in`, `home` and `green-tea-details`. Users do not see drafts. For a design of your own, the
[Figma plugin](guide.md#start-from-a-figma-design) makes this file.

## 3. Connect the details screen

Open `green-tea-details`. **Connect**, on the right, lists what the design could not say.

1. Under **One item**, press **Connect**. The address is `/teas/{id}`. Paste an example answer, and the names fill themselves in:
   ```json
   { "id": 3, "title": "Oolong", "price": 5.2, "description": "Half way between green and black.", "image": "http://localhost:8070/tea.png" }
   ```
   Check that each text has the right name next to it, and press **Connect**. The screen now shows the example.
2. Under **Buttons**, connect **Add to cart**. Send to `/cart`, and next to **The id this screen was opened with**, write
   `id`. The message when it worked is `In your cart`.
3. Press **Release to everyone**.

## 4. Connect the list

Open `home`. Under **Lists**, press **Connect** next to the cards. The address is `/teas`, and an example answer is:
```json
[{ "id": 1, "title": "Sencha", "price": 4.5, "image": "http://localhost:8070/tea.png" }]
```
The first card becomes the pattern for every tea. A tap opens the details screen and passes the tea's `id` along, because the design linked
the two. Release this screen too.

## 5. Connect the sign-in

Open `sign-in`. The **Sign in** button already opens `home`, because the design says so. Press **Change** next to it, choose **Send to a
server**, and enter `/sign-in`. The names of the fields are filled in, and it still opens `home` afterwards. Press **Connect**.
Release it, and look at the app: the sign-in screen is there, without a restart.

Try `ada@test.org` first. The server refuses it, and the reason appears under the field. Then use any address that ends in `@example.com`.
You are in the shop. Tap a tea, and add it to your cart.

## 6. Change it while it runs

Open `home` in the dashboard, click **Good morning**, change its text, and release. This preview says that the
list could not be loaded, because a release takes the examples out. The app still loads it. Press **Example** next to `teas` to see it here too. The app shows the new text in a moment.

With real users, type a percentage next to **Release** instead. Only that share gets the new screen, and **Take back** undoes it.

## What to change for a real app

- **Login:** this dashboard lets everyone in, which is only safe because the server listens on your own computer. Return a `DashboardUser`
  from [your own login](guide.md#edit-and-release-in-the-browser).
- **Storage:** the sample forgets everything when it stops. Use [`weft-postgres`](guide.md#save-screens-and-rollouts).
- **Pictures:** keep them on a picture server with `https`. `coilImages()` loads nothing else unless you allow it, as this app does. The
  dashboard only shows `https` pictures, so here you see a label in their place.
- **Phones:** the app here runs on the desktop to keep the setup short. `WeftHost` and the rest are the same on Android, iOS and the web.
- **Trust:** [sign your screens](guide.md#signed-documents), so nobody in between can change them.
