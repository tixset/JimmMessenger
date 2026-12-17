# Public distribution

The project uses the Android Gradle Wrapper, with builds configured in Jenkins and GitHub Actions. Release APKs must be signed with a release key before distribution. The debug build exposes components used for local automation. [Build and signing guide](BUILD.md)

## Code and assets

| Material | Distribution status |
|---|---|
| Android app and inherited OSCAR code in `legacy-core` | Confirm the applicable license and copyright notices before publishing. |
| Bundled Kolobok archive, extracted images and catalog | The archive includes copyright notices and conditions for use and redistribution. Confirm that the intended distribution is covered. |
| Other application graphics, sprite sheets and notification sounds | Record sources and permissions, or replace the files with resources cleared for distribution. |

The initial public Git history should be prepared from the reviewed file tree. Existing commits contain addresses from the private development environment. An isolated copy also lets maintainers review the author identity associated with the public commit.

The legacy probe requires a server address. The debug automation reads the account or network settings on the device. Configure a test server explicitly when using those tools.
