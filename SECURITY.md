# Security policy

## Reporting a vulnerability

Please report security issues privately through GitHub's
**Report a vulnerability** button on the Security tab of this repository.
Do not open a public issue for exploitable problems.

## Security notes for users

- WallMaster reads images from a folder **you** choose and hands file paths
  to your OS / desktop environment. It never uploads your images anywhere.
- The optional web control panel (`wallmaster serve`) binds to `127.0.0.1`
  by default. Only bind to `0.0.0.0` on networks you fully trust — anyone who
  can reach the panel can change your wallpaper and settings while it runs.
- The panel validates image names and refuses path traversal outside the
  configured wallpaper folder and the bundled `samples/` folder.
- Never commit API keys, signing keystores, or `.env` files — they are covered
  by `.gitignore`. If an image-source API is ever added, store keys in the
  OS keyring/environment, not in `config.json`.
