# Additional Camera System — Implementation Scope

Baseline: `baseline/build88` / Build #88 source lineage. This work stays on `feature/additional-camera-system` until reviewed. The original Build #88 APK, package name, signing identity, and release artifacts must remain untouched.

## Ten approved implementation requirements

1. **Default Camera in both lists** — The permanent Default Camera appears in both Camera List and Scene Collection List (SCList). It cannot be deleted.
2. **Additional Camera creation** — Add Camera creates a distinct Camera Object in the same Scene, assigns a stable unique ID and sequential display name (Camera 01, Camera 02, ...), and automatically adds it to both lists. Creating one must not change the current MainViewport view.
3. **Two-way list synchronization** — Camera List and SCList represent the same camera records. Add, rename, duplicate, delete, and active-camera changes must be reflected consistently in both views. Selecting a camera row for editing must not silently switch the viewport.
4. **Active Camera / MainViewport** — The Default Camera is the initial MainViewport view. Switching the Active Camera changes the perspective for the entire MainViewport and all scene content; it does not duplicate or replace scene objects.
5. **Camera hierarchy** — Camera Objects participate in SCList hierarchy and support Parent and Unparent with compatible scene objects. Preserve world transform when changing parent, following the existing SceneManager hierarchy rules. Prevent cycles and invalid parent links.
6. **Separate camera states** — Keep Selected Camera (property editing), Active Camera (MainViewport/render view), and Parent Camera (hierarchy relationship) as separate concepts and state.
7. **Save / Load** — Persist camera identity, name, camera perspective state (position, rotation/orbit, target, zoom distance, FOV), active-camera identity, and parent relationship in the project file. Add backward-compatible schema migration so existing projects from schemas 1–5 still load with a protected Default Camera.
8. **Shared camera navigation** — Apply the agreed gesture mapping consistently to Default and Additional Cameras: one-finger horizontal swipe moves camera laterally; one-finger vertical swipe looks up/down; two-finger vertical pan moves camera position vertically; pinch-out zooms in and pinch-in zooms out. Keep gesture routing distinct to prevent accidental camera-object transforms.
9. **Pan Hand + reduced shared zoom sensitivity** — Provide a Pan Hand navigation control. Reduce pinch zoom sensitivity slightly from the current `0.007f` baseline and use the same setting for every camera.
10. **Camera Perspective View floating controls** — Provide a Settings icon that opens/closes a collapsible floating panel with Portrait View and Landscape View adjustment options. Show two additional clickable placeholder icons with no action yet; do not attach accidental or placeholder behavior.

## Orientation composition adjustment (approved detail)

Crafts3D remains **permanently locked to Landscape**. Portrait View is a camera-composition/frame mode inside the landscape editor; it must never rotate the app UI or enable Android portrait orientation.

- Provide two independently stored composition profiles: **Landscape** and **Portrait**. Switching the selected profile changes the camera framing guide/output aspect only; it must not rotate the editor or move/scale scene objects.
- Landscape profile uses a 16:9 composition frame. Portrait profile uses a 9:16 composition frame, displayed as a centered portrait frame/guide within the still-landscape MainViewport.
- Each profile has its own **Position X**, **Position Y**, **Zoom**, and **Field of View** controls, plus **Center / Fit Subject** and **Reset** actions. Position X/Y are framing offsets (camera target/framing), not transforms on scene objects. Zoom changes camera distance; FOV adjusts lens coverage.
- Adjusting one profile must not modify the other. Save and restore both profiles with the project, including the currently selected composition profile.
- Keep the Active Camera perspective state distinct from the selected composition profile. These controls adjust the active camera's composition profile, not the selected camera object's transform or parent.
- No automatic phone-orientation switching is needed because the app remains landscape-only.

## Architecture and safety constraints

- A Camera Object is scene data; a Camera View/Rig is renderer navigation state. Do not render a camera as an ordinary cube/primitive.
- One shared Scene remains visible through whichever camera is Active.
- Camera List is one collapsible list control; Add Camera is inside that list, not a separate floating Add Camera button.
- Camera List remains accessible while viewing any Active Camera perspective.
- Keep camera object selection/editing separate from Look Through Camera and Active Camera behavior.
- Save/load and hierarchy operations must fail closed on invalid IDs, cycles, missing parents, non-finite camera values, or incompatible data.
- Preserve existing scene objects, modeling tools, lighting, and all Build #88 behavior. Do not add or modify Subdivide + Smooth regression tests as part of this feature.
- No APK build, release signing, merge, or changes to the protected baseline without separate explicit approval.

## Suggested implementation order

A. Camera data model and protected Default Camera; B. SceneManager registration, hierarchy, and SCList row behavior; C. camera list / active-camera synchronization; D. project codec schema migration and round-trip tests; E. renderer camera-rig switching; F. gesture routing and shared zoom; G. floating controls and orientation adjustment; H. focused integration and regression validation.
