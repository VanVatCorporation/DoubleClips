# Template project ZIP ("Edit with my resources"): what the server needs

An author can let viewers open the whole project behind a template. The apps send one more file when posting and expect one more
link when listing. Both are optional, so older apps and older templates keep working.

## 1. `POST /doubleclips/api/post-template` (multipart, unchanged otherwise)

| Part | Kind | When | Value |
|---|---|---|---|
| `editWithResources` | text field | always (new apps) | `"true"` or `"false"` |
| `projectZip` | file, `project.zip`, `application/zip` | only when `editWithResources` is `"true"` | the project |

- Accept at most one `projectZip`. It is a separate part: do not add it to `videoFiles`, `additionalResourceName` or the content folder.
- With multer, add it to `upload.fields([... , { name: 'projectZip', maxCount: 1 }])`. Without that, multer refuses the whole post
  ("Unexpected field").
- Ignore the file when `editable` is `"false"`.
- Check that the file starts with `PK`. Never unpack it on the server.
- Only a signed-in request (JWT) may send one, otherwise `401`. The server takes a project of up to 500 MB
  (`DoubleClips:MaxProjectZipBytes`).
- It holds the project's videos, so it can be large. Raise the size limit of this route (and of nginx, `client_max_body_size`), and
  answer `413` when a file is over it.

## 2. Every endpoint that returns templates (lists, search, liked, saved, single)

| Field | Type | Value |
|---|---|---|
| `templateProjectLink` | string or null | full `https://` address of the ZIP, null when the author shared none or `editable` is false |

The apps show "Edit template" only when this link is there and `editable` is not false. They download it with a plain `GET`
(no login header), so it needs the same public access as the preview video. Send `Content-Length`: the progress bar uses it.

## 3. Life of the file

- Delete the ZIP when the template is deleted.
- If an author can turn `editable` off later, stop returning the link and delete the ZIP.
- Opening the project is reported through the existing `increment-use`.

## What is in the ZIP

One folder named after the template, the same layout as a normal project export: `project.properties`, `project.timeline`,
`project.settings`, `preview.png`, `Clips/`, `Fonts/`, `Cutouts/`. Only files the timeline uses are included. No device paths, unused
media, exports or version history.
