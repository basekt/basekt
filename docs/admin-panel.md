# Admin panel and themes

**The admin panel** (`basekt-admin-ui`) is a React, shadcn/ui and Tailwind app prebuilt into the jar, so the host
needs no Node. It renders every screen from the [admin API](admin-api.md)'s `/schema`, so adding a resource needs no
panel change:

- a sidebar of what the caller may see, under its headings and with each resource's [icon](#resource-view-layouts),
  which below 768px wide opens from a menu button as a drawer, and a home screen with the
  [reports](aggregates-reports.md#reports) they may read, as charts, with a [range picker](aggregates-reports.md#rolling-ranges) and a range menu on each card;
- lists with [search](admin-api.md) (text fields and ids), filters, sort, cursor paging, bulk delete and CSV export, and the [deleted records](#deleted-records)
  to restore;
- forms with a widget per field type, a [visual Markdown editor with a formula menu](rich-text.md#the-admin-panels-editor)
  for Markdown fields, including a searchable picker for references, and validation errors and hook
  vetoes shown on their fields. A create form asks for the id first when the resource has
  [natural ids](schema.md#natural-ids);
- an error card that says when the server couldn't be reached, shows the [request id](schema.md#request-ids-and-server-errors),
  and copies a report or downloads the page's recent failed calls (kept in memory only) for whoever runs the panel.

It hides what the caller's roles don't allow, signs in with a name and password, a bearer token, or the host's cookie
session ([signing in](#signing-in)), and has light and dark modes.

![The sample shop's products in the admin panel](assets/staff-products.jpg)

## Signing in

With no more set up, the panel rides the host's cookie session, or asks for a bearer token to paste. It can also sign
staff in with a name and a password through the host's login route, or through an identity provider. Whichever way, the
token is kept like a pasted one: in the tab's `sessionStorage` when "Keep me signed in in this tab" is ticked, in
memory otherwise, never in `localStorage`. Pasting a token stays one click away.

### A login route

Point the panel at the host app's login route:

```kotlin
install(BaseKtAdminUi) {
    login { path = "/auth/login" }   // POST {"email": …, "password": …} → {"token": …}
}
```

The sign-in screen then asks for the email and the password, posts them as JSON to that route, and keeps the token in
the answer's `token` property like one pasted, sending it as a bearer token. `usernameField`, `usernameLabel`,
`passwordField` and `tokenField` fit other shapes, such as `{"username": …}`, and every setting can also come from
`basekt.adminUi.login`. The path must be on the panel's own server, so a password never goes anywhere else. A 401 or
403 shows the route's own message on the form.

### Refreshing the token

Short-lived tokens need refreshing, or staff are signed out each time one expires. The login route may also answer a
refresh token and the token's life in seconds; give the panel the route that renews them:

```kotlin
install(BaseKtAdminUi) {
    login {
        path = "/auth/login"           // → {"token": …, "refreshToken": …, "expiresIn": 900}
        refreshPath = "/auth/refresh"  // POST {"refreshToken": …} → the same shape
    }
}
```

A minute before the token expires (halfway, for one that lives under two minutes), the panel posts the refresh token to
`refreshPath` and keeps what comes back. An answer without a new refresh token keeps the old one, though a route that
issues a new one each time, and refuses one used twice, is safer. Without `expiresIn`, the panel reads the expiry from
the token when it is a JWT, and leaves an opaque token alone. When the route refuses, the panel signs the viewer out
and says their session ended; when the server can't be reached it tries again every few seconds while the token is
still valid. A tab reopened after the token expired refreshes before it loads anything.

The refresh token goes to `refreshPath` and nowhere else: never into the API's calls, a URL or an error report. Without
a `refreshPath`, the panel doesn't keep it at all. `refreshTokenField` and `expiresInField` rename the properties
(`basekt.adminUi.login.refreshPath`, and so on). The [sample shop](building.md#the-samples) has a login route that
answers a 15-minute JWT and a refresh token that works once, in `StaffLogin.kt`.

### An identity provider

The panel can run an identity provider's own sign-in instead, and send the provider's **ID token** as the bearer token.
The host checks that token as it would any from the provider (with `basekt-auth`'s JWT support, against the provider's
keys), and the provider's SDK refreshes it in the browser. The SDK keeps the provider's refresh token and sends it only
to the provider; the panel never sees it. Its code loads only when a viewer signs in, so a panel without a provider
costs nothing more.

**Firebase Authentication**, from the project's Web config:

```kotlin
install(BaseKtAdminUi) {
    firebase {
        apiKey = "AIza…"                        // the Web config's key, public by design
        authDomain = "my-project.firebaseapp.com"
        providers = listOf("password", "google.com")
    }
}
```

`password` shows an email and password form; each other id, such as `google.com`, `microsoft.com`, `apple.com`,
`oidc.<name>` or `saml.<name>`, a "Continue with" button that opens the provider in a popup. Enable each one in the
Firebase console, and add the panel's host to its authorized domains. Firebase keeps its session in the tab like the
panel does.

**OpenID Connect**, with the authorization code flow and PKCE:

```kotlin
install(BaseKtAdminUi) {
    oidc {
        issuer = "https://id.example.test/realms/staff"
        clientId = "admin-panel"                            // a public client
        label = "staff account"                             // "Continue with staff account"
        // scopes = listOf("openid", "profile", "email", "offline_access") by default
    }
}
```

Register `https://<your host>{path}/signed-in` (such as `https://example.test/admin/signed-in`) as the client's
redirect URI. The panel reads the issuer's discovery document, sends the viewer there, and brings them back to the page
they were on. Ask for `offline_access` so the issuer gives a refresh token: without one, the panel signs the viewer out
when the ID token expires. The issuer must allow the panel's origin for its token endpoint (CORS).

Settings can come from `basekt.adminUi.firebase`, `basekt.adminUi.oidc` and `basekt.adminUi.supabase` too. One provider
at a time, and not with a login route.

**Supabase Auth**, with password sign-in and PKCE OAuth redirects:

```kotlin
install(BaseKtAdminUi) {
    supabase {
        url = "https://xyzcompany.supabase.co"
        anonKey = "eyJ…"                            // the project's public anon key
        providers = listOf("password", "google", "discord")
    }
}
```

Pair this with `basekt-auth-supabase` on the server. Add `https://<your host>{path}/signed-in` to the Supabase project's
allowed redirect URLs when enabling OAuth providers; `password` posts to `/auth/v1/token?grant_type=password` and
refreshes through `/auth/v1/token?grant_type=refresh_token`.

### What is checked

`BaseKtAdminUi` checks its sign-in settings when it is installed, and lists every problem at once: a login or refresh
path that isn't a path on this server, a refresh route without a login route, blank field names, a Firebase auth domain
that isn't a host name or a provider id it can't use, an OIDC issuer that isn't `https` (`http` only on `localhost`),
a missing client id, scopes without `openid`, and two ways of signing in configured at once.

## Links to your site

A record often has a page on the host app's own site: a lesson, a product, a post. Give its resource a link, and the
panel shows a **View on site** button on the record's page and an icon on its row in the list, each opening in a new
tab:

```kotlin
resource("lessons") {
    string("title") { required() }
    string("slug")
    adminLinks {
        link("View on site", "/lessons/{id}")
        link("Preview", "/preview?slug={slug}")
    }
}
```

`{id}` and `{field}` stand for the record's id and a field's value, written into the address percent-encoded, so a value
can't change where the link goes. A link is left out of a record that has no value for one of its placeholders.
`adminLink(label, url)` adds a single link. An address must be a path on the same server (`/lessons/{id}`) or an `http`
or `https` address; the labels are 1 to 40 characters, and a placeholder may name the id or a field the panel can show
(not a hidden one). `BaseKtAdmin` refuses a schema with a link that breaks these, listing every problem when the app
starts.

For a link in the panel's top bar to the whole site, set one on the panel:

```kotlin
install(BaseKtAdminUi) {
    siteLink("Open site", "/")   // or basekt.adminUi.siteLink.label and .url
}
```

The other direction, from a page of your site to the panel, is a plain link to `{path}/r/{resource}/{id}`, such as
`/admin/r/lessons/quadratics`. The panel asks for sign-in if the visitor isn't, and only the app knows who may see the
link.

## Live, read-only resources

A resource served by the application's own code, such as [live data](schema.md#live-data-from-your-own-code), comes in
the admin API's `/schema` with `"readOnly": true`, only the `read` operation, and `filters`: each field a list may
be filtered on and the operators it takes. Its `sortable` and `searchable` fields are the ones its provider can sort
and search, and search finds a record by its id only when the provider filters `id` with `eq` or `in`. The panel lists it with a **Read-only** badge and no New, edit, delete or bulk delete; its filter menu
offers only those fields and operators, and only those columns sort. Its actions are buttons as on any record, and
the list shows no total, since a provider pages its records without counting them. A resource whose fields take
every operator their type allows has `"filters": null`.

## Deleted records

A resource that [keeps its deleted records](deleted-records.md) has a **Live** and **Deleted** switch over its list,
for callers who may delete. A delete there says the records can be restored. The deleted records show when each was
deleted, and have no New button or page of their own: select some to **Restore** them, with the records their delete
cascaded to, or to **Delete forever**. Search, filters, sort and the CSV export work on them as on the live ones.

## Markdown fields

A [Markdown field](rich-text.md#the-admin-panels-editor) is edited with a visual editor and a formula menu.

## Themes

Its theme is typed Kotlin that becomes CSS variables at runtime, so changing it needs no rebuild:

```kotlin
install(BaseKtAdminUi) {
    brand { name = "Shop"; logo = "/static/logo.svg" }
    theme {
        use(Theme.fromCss(File("theme.css").readText()))   // optional: a theme from ui.shadcn.com/themes
        radius = Radius.rem(0.5)
        light { this[Token.Primary] = Oklch(0.511, 0.262, 276.966) }
        dark { this[Token.Primary] = Hex("#818cf8") }
    }
}
```

Reports are drawn in the theme's `chart-1` to `chart-5` colours.

## Resource view layouts

A resource can declare presentation hints with `adminView` in `basekt-admin-api`:

```kotlin
model<Poster>("posters") {
    field(Poster::title) { required() }
    field(Poster::artist)
    field(Poster::era)
    field(Poster::imageUrl)
    field(Poster::position) { required() }
    adminView {
        cards {
            media(Poster::imageUrl)
            title(Poster::title)
            subtitle(Poster::artist)
            badge(Poster::era)
        }
        detailLayout = DetailLayout.SPLIT   // PAGE (default), SPLIT, or SHEET
        reorderable(Poster::position)
    }
}
```

- `cards` enables a **Grid / Table** toggle on the list view, rendering each record as a card with optional image/file
  preview, title, subtitle and badge.
- `DetailLayout.SPLIT` opens an inline inspector beside the list on wide viewports, taking up to half the width, and a
  slide-over sheet on narrow ones; `DetailLayout.SHEET` opens a slide-over sheet at every viewport width.
- `reorderable` adds drag-and-drop and accessible up/down controls when the caller may update the resource, writing the
  updated `Int` or `Long` position field through the admin API.
- `aside("era", "position")` puts those fields in a column beside the others in the record's form, once the form is wide
  enough (it follows the form's own width, so it works in an inspector too). Put references, kinds and flags there, and
  the text being written keeps the width.
- `folded("notes")` keeps a rarely filled field closed behind an "Add notes" button until it has a value.
- `icon("image")` shows a [Lucide](https://lucide.dev/icons) icon beside the resource in the menu and on the home
  screen, named as on that site (`graduation-cap`, `building-2`). Without one, a resource shows a table. The panel
  fetches the icons once, the first time one is shown, as a file of their own (770 kB, 200 kB gzipped), so a panel
  that names none never loads them. A name the panel's Lucide doesn't have shows a table, and the browser's console
  names it.

`BaseKtAdmin` validates every `adminView` field reference and numeric type at startup, and that an icon's name is in
Lucide's form: lower case, with dashes.

A record's page shows its form on a card, and keeps its Save button in reach at the bottom of the screen. A Markdown editor starts at a few lines and grows
with its text. While it is being edited, it shows one row of formatting buttons: bold, italic, strikethrough, code,
heading and subheading, bulleted and numbered lists, quote, link, picture (where the field allows pictures), table,
undo and redo, the formula menu (where it allows formulas), and the Visual and Markdown tabs. An item of a list (an
option, a hint) gets a smaller one: the marks, link, picture and formula menu. Each button runs the
editor's own command, so it writes the same Markdown as typing would. The picture button takes an address or, on a
field with an [image bucket](rich-text.md#images-and-storage), a picture chosen from the computer. Over the Markdown
source the Visual and Markdown tabs always show, and switching tabs moves the focus into the box switched to.

## Lists and embedded items

A [list or object list](schema.md#lists-and-embedded-items) is edited inside its record's form, item by item: each item
with the widget of its type (a text box, a Markdown editor, a reference picker), or, for an object list, a card with
the item's own fields. Items are added, removed and moved up or down, and the whole list is saved with the record. An
item's id is kept but not shown. An error on an item (`steps.1.text`) appears under its list as "Step 2, text: …".

A table keeps each cell to one line. The ids of a resource with an [id format](schema.md#id-formats) show their last 8
characters, the part of an ObjectId that differs between records and a UUID's random end, with the whole id in a
tooltip, and the ID column says which format they are; other ids show whole. A cell cut off where its column ends
shows its whole text in a tooltip on hover.
In a table, an object list shows its count ("4 steps") and a reference list the labels of what it points to. The filter
menu offers `has` for a list.

`adminView { listStyle("steps", ListStyle.TABS) }` chooses how a list's items are laid out in the form:

| Style | Looks like | Suits |
|---|---|---|
| `CARDS` (default) | a card per item, its fields stacked | items of a few fields |
| `ROWS` | a line per item, its fields side by side, every item in view | short items read together, such as a question's options |
| `TABS` | a tab per item, named by its text (with a check when its first true-or-false field is on), one shown at a time, and a `+` tab that adds one | long items, such as a lesson's sections |

## Naming records

Where a record points to another one (a list cell, a detail view, a reference picker), the panel shows the other
record's label, not its id. The id stays in the link's tooltip. `label` in `adminView` says how a record is named: a
field, or a template whose `{field}` placeholders are filled in.

```kotlin
resource("writers") {
    string("firstName")
    string("lastName") { required() }
    adminView { label("{lastName}, {firstName}") }   // or label("lastName")
}
```

A placeholder with no value is left out, with the separator it leaves dangling: a writer with no first name is
`Byron`, not `Byron,`. Without `label`, a record is named by its first text field.

When a template isn't enough, give `BaseKtAdmin` a function. It wins over the schema; returning `null` falls back to it.

```kotlin
install(BaseKtAdmin) {
    label("questions") { record -> (record["text"] as? Value.Text)?.value?.lineSequence()?.firstOrNull() }
}
```

Labels are worked out on the server and read through the resource service, so a caller only gets the labels of records
they may read, within their scopes; any other reference shows its id. A label is at most 120 characters.

## Extending the panel

For bespoke resource workspaces or standalone operator pages in React and TypeScript, `basekt-admin-ui.jar` bundles the
TypeScript SDK under `basekt-admin-ui-sdk/` (`src/`, `wire/`, `package.json`). Unpack `basekt-admin-ui-sdk/` in Gradle,
import `@basekt/admin-ui` (`App`, `usePanel`, `ListView`, `RecordInspector`, shadcn/ui primitives and `@wire` types),
pass `customResourceViews` and `customPages` to `<App />`, build with Vite into `src/main/resources/<assetsRoot>/`, and
point `BaseKtAdminUi` at `assetsRoot`:

```kotlin
install(BaseKtAdminUi) {
    assetsRoot = "custom-admin-ui"
}
```

`BaseKtAdminUi` continues to serve `theme.css`, `basekt-admin-config` (brand, sign-in provider, paths) and cache headers
from the shell it builds out of your bundle's `.vite/manifest.json` (`build.manifest = true` in `vite.config.ts`).

## Working on the panel

The panel's source is in `admin/basekt-admin-ui/web`. See [Building](building.md#the-admin-panel) for running it with
hot reload.
