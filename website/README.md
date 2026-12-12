# Parchment documentation

[parchment.tinkernorth.com](https://parchment.tinkernorth.com/) is a static Astro site. The default guides target the artifacts available on Maven Central. [Next](https://parchment.tinkernorth.com/next/) previews a specific source revision and has separate install instructions. Search runs in the browser and loads its index on demand. Reading guides and following source links works with JavaScript disabled.

## Work locally

Use Git, Node 26 with npm and Python 3.11 or newer. Start in this directory.

```sh
npm run sources
npm ci --ignore-scripts
npm run dev
```

The first command fetches the public release tag and preview revision if they are missing. Astro reads the matching Markdown directly from Git. Development and production builds copy the sample artwork, fonts and licenses into the ignored `public/assets` directory. Screenshots in `public/screens` come from the Android sample. Keep all screenshots free of personal data.

## Verify a change

```sh
npm run format
npm run check
python3 -B scripts/reference_test.py
python3 -B scripts/samples.py --check
./node_modules/.bin/playwright install chromium --only-shell
npm run browser
```

The output tests check links, fragments, search coverage, version boundaries, canonical URLs, the sitemap and funding accounts. Playwright serves `dist` on loopback and tests navigation, responsive layouts, keyboard controls, search and accessibility in both color schemes. Use `npm run preview` for manual inspection.

To review a pull request without a local build, download the `documentation-preview` artifact from its documentation workflow within seven days. Extract the zip, then run `python3 -m http.server --bind 127.0.0.1 4391` in the directory containing `index.html`. Visit [the local preview](http://127.0.0.1:4391/).

For the Android examples, use JDK 21 and an Android SDK with platform 37. Set `ANDROID_HOME` and run `python3 tests/consumer/check.py`. It extracts Kotlin, Java, Gradle and XML from the stable guides, assembles two temporary Android apps against published artifacts and exercises them with Robolectric. The test project is independent of the library modules in this checkout.

## Update the content

- Edit the setup tutorials in `src/content`. See `src/lib/content.mjs` for the mapping from pinned usage guides, Android samples and changelog sections to pages. Keep the default install path on Maven Central.
- Set the release and preview revisions in `src/lib/paths.mjs`, the reference generator and `scripts/samples.py`. Fetch the new objects, refresh the checkout commands in the preview guide and check the labels in the README, site and tests. Advance stable only after both Maven artifacts can be consumed.
- Run `python3 scripts/samples.py` to regenerate the sample index. Review the source links, example names and screenshots together. The current preview includes [the sample gallery proposal](https://github.com/TinkerNorth/parchment/pull/207).
- Follow the [API reference instructions](scripts/reference.md) to regenerate declarations from actual AARs. Keep the focused guide links and the declared signatures in sync.
- Keep the three support links in `src/lib/paths.mjs` aligned with [the project funding accounts](../.github/FUNDING.yml).

## Deploy

[The documentation workflow](../.github/workflows/website.yml) tests pull requests. Only a successful build and Android example run on `main` can publish the static artifact to the `github-pages` environment. The deploy job alone gets the Pages and identity token permissions. The workflow can also be run manually on `main`.

GitHub Pages holds the custom domain setting. Public DNS maps `parchment.tinkernorth.com` to `tinkernorth.github.io`. Leave HTTPS enforcement enabled. Check the homepage, both setup paths, the version switch and the support links after deployment. To roll back, revert the site changes through a pull request and let the same checks publish the previous site. This workflow does not publish Android artifacts or create release tags.
