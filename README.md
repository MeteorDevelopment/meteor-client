<p align="center">
<img src="https://meteorclient.com/icon.png" alt="meteor-minus-logo" width="15%"/>
</p>

<h1 align="center">Meteor Minus - I love wasting Claude Tokens</h1>
<p align="center">A friendly, cheeky little fork of <a href="https://github.com/MeteorDevelopment/meteor-client">Meteor Client</a> with rejected PRs, removed modules, and small tweaks built in.</p>
<div align="center">
    <img src="https://img.shields.io/github/last-commit/j1mal/meteor-minus" alt="GitHub last commit"/>
    <img src="https://img.shields.io/github/v/release/j1mal/meteor-minus?include_prereleases&label=release" alt="GitHub release"/>
    <img src="https://img.shields.io/github/issues/j1mal/meteor-minus" alt="GitHub issues"/>
    <br>
    <img src="https://img.shields.io/github/languages/code-size/j1mal/meteor-minus" alt="GitHub code size in bytes"/>
    <img src="https://img.shields.io/endpoint?url=https://ghloc.vercel.app/api/j1mal/meteor-minus/badge?filter=.java$&label=lines%20of%20code&color=blue" alt="GitHub lines of code"/>
</div>

## Usage

### Building
- Clone this repository
- Run `./gradlew build`

### Installation
Drop the compiled `.jar` from [Releases](https://github.com/j1mal/meteor-minus/releases) into your Fabric `mods` folder alongside **Fabric API**.  
*Keeps the `meteor-client` mod ID intact so standard Meteor addons work alongside it (do not install base Meteor Client at the same time).*

## Contributions
Pull requests are welcome as long as the guidelines below are met:

- The GPLv3 license header must be applied to all Java source code files.
- IDE or system-related files should be added to `.gitignore` and never committed.
- Match the existing code style and favour readability over compactness.
- Refer to the [Google Java Style Guide](https://google.github.io/styleguide/javaguide.html) if needed.

## Bugs and Suggestions
Bug reports and suggestions specific to Meteor Minus should be made in this repo's [issue tracker](https://github.com/j1mal/meteor-minus/issues) — do not report fork-specific issues to upstream Meteor.

## Upstream & Donations
Meteor Minus is built directly on [Meteor Client](https://meteorclient.com/) by **MeteorDevelopment**.  
All credit for the core client architecture belongs to the upstream team. If you want to support their work, donations can be made via their official [website](https://meteorclient.com/donate).

## Credits
[MeteorDevelopment](https://github.com/MeteorDevelopment) for [Meteor Client](https://github.com/MeteorDevelopment/meteor-client)  
[Cabaletta](https://github.com/cabaletta) and [WagYourTail](https://github.com/wagyourtail) for [Baritone](https://github.com/cabaletta/baritone)  
The [Fabric Team](https://github.com/FabricMC) for [Fabric](https://github.com/FabricMC/fabric-loader) and [Yarn](https://github.com/FabricMC/yarn)

## Licensing
This project is licensed under the [GNU General Public License v3.0](https://www.gnu.org/licenses/gpl-3.0.en.html). 

If you use **ANY** code from the source:
- You must disclose the source code of your modified work and the source code you took from this project. This means you are not allowed to use code from this project (even partially) in a closed-source and/or obfuscated application.
- You must state clearly and obviously to all end users that you are using code from this project.
- Your application must also be licensed under the same license.
