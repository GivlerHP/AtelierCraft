(function () {
    'use strict';

    let fs, path, directory, timer, session, seen, lastError;
    const actions = [];
    const AUTO_SAVE_DELAY = 500;

    function readPick() {
        const file = path.join(directory, 'pick.json');
        if (!fs.existsSync(file) || fs.statSync(file).size > 2000000) return null;
        return JSON.parse(fs.readFileSync(file, 'utf8'));
    }

    function openProject(pick) {
        const size = pick.width;
        if (typeof pick.session !== 'string' || typeof pick.name !== 'string'
                || typeof pick.png !== 'string' || !Number.isInteger(size)
                || size !== pick.height || size < 1 || size > 512) {
            throw new Error('Invalid texture selection from Minecraft');
        }
        newProject(Formats.java_block);
        if (!Project || Format.id !== 'java_block') throw new Error('Could not create the LivePaint project');
        Project.name = 'AtelierCraft LivePaint - ' + pick.name;
        Project.texture_width = size;
        Project.texture_height = size;
        Project.box_uv = false;
        const texture = new Texture({name: pick.name.split(':').pop() + '.png', width: size, height: size});
        texture.fromDataURL('data:image/png;base64,' + pick.png).add(false);
        texture.uv_width = size;
        texture.uv_height = size;
        const preview = new Cube({name: 'Texture preview', from: [0, 0, 0], to: [16, 16, 16], box_uv: false}).init();
        for (const face of Object.values(preview.faces)) {
            face.texture = texture.uuid;
            face.uv = [0, 0, size, size];
        }
        Canvas.updateAll();
        texture.select();
        if (Modes.paint) Modes.paint.select();
        session = {
            id: pick.session, project: Project, texture, size, revision: Date.now(), lastImage: null,
            texturePath: pick.texturePath, resourcePacks: pick.resourcePacks,
            destination: null, autoSave: false, pendingImage: null, saveAfter: 0
        };
        Blockbench.showQuickMessage('LivePaint: ' + pick.name, 2500);
    }

    function canvasImage() {
        if (!session || Project !== session.project) throw new Error('Select the active LivePaint project');
        const canvas = session.texture.canvas;
        if (!canvas || !session.texture.img || !session.texture.img.complete) {
            throw new Error('Wait for the LivePaint texture to load');
        }
        if (canvas.width !== session.size || canvas.height !== session.size) {
            throw new Error('Keep the original texture dimensions');
        }
        return canvas.toDataURL('image/png');
    }

    function writeAtomic(target, content, encoding) {
        const temporary = target + '.' + Date.now() + '-' + Math.random().toString(36).slice(2) + '.tmp';
        const descriptor = fs.openSync(temporary, 'wx');
        try {
            try {
                fs.writeFileSync(descriptor, content, {encoding});
            } finally {
                fs.closeSync(descriptor);
            }
            fs.renameSync(temporary, target);
        } finally {
            if (fs.existsSync(temporary)) fs.unlinkSync(temporary);
        }
    }

    function send(restore, image) {
        const update = {
            session: session.id,
            revision: session.revision + 1,
            restore,
            png: restore ? '' : image.split(',')[1]
        };
        writeAtomic(path.join(directory, 'update.json'), JSON.stringify(update), 'utf8');
        session.revision = update.revision;
    }

    function entry(file) {
        try {
            const stat = fs.lstatSync(file);
            if (stat.isSymbolicLink()) throw new Error('Symbolic links are unsupported: ' + file);
            return stat;
        } catch (error) {
            if (error.code === 'ENOENT') return null;
            throw error;
        }
    }

    function textureTarget(destination, createDirectories) {
        const pack = entry(destination.pack);
        const metadata = entry(path.join(destination.pack, 'pack.mcmeta'));
        if (!pack || !pack.isDirectory() || !metadata || !metadata.isFile()) {
            throw new Error('Choose a resource pack folder containing pack.mcmeta');
        }
        let folder = destination.pack;
        for (const segment of destination.parts.slice(0, -1)) {
            folder = path.join(folder, segment);
            const stat = entry(folder);
            if (stat && !stat.isDirectory()) throw new Error('Expected a folder at ' + folder);
            if (!stat && createDirectories) fs.mkdirSync(folder);
        }
        return destination.file;
    }

    function readExisting(file) {
        const stat = entry(file);
        if (!stat) return null;
        if (!stat.isFile() || stat.size > 16777216) throw new Error('Cannot safely replace ' + file);
        return fs.readFileSync(file, 'base64');
    }

    function choosePack() {
        const parts = typeof session.texturePath === 'string' ? session.texturePath.split('/') : [];
        if (parts[0] !== 'assets' || parts.length < 4 || !/\.png$/i.test(parts[parts.length - 1])
                || parts.some(part => !/^[a-z0-9_.-]+$/i.test(part) || part === '.' || part === '..')
                || typeof session.resourcePacks !== 'string') {
            throw new Error('Minecraft did not provide a usable texture path. Update AtelierCraft and pick the face again.');
        }
        const resourcePacks = fs.realpathSync(session.resourcePacks);
        const selected = Blockbench.pickDirectory({title: 'Choose a folder resource pack', startpath: resourcePacks});
        if (!selected) return;
        const pack = path.join(resourcePacks, path.basename(selected));
        if (path.relative(resourcePacks, fs.realpathSync(path.dirname(selected))) !== '') {
            throw new Error('Choose a folder directly inside this Minecraft instance’s resourcepacks directory');
        }
        const destination = {pack, parts, file: path.join(pack, ...parts)};
        destination.expected = readExisting(textureTarget(destination, false));
        session.destination = destination;
        session.autoSave = false;
        session.pendingImage = null;
        Blockbench.showMessageBox({title: 'LivePaint resource pack', message: destination.file});
    }

    function saveToPack(image) {
        const destination = session.destination;
        if (!destination) throw new Error('Choose a resource pack first');
        const file = textureTarget(destination, false);
        if (readExisting(file) !== destination.expected) {
            throw new Error('The PNG changed on disk. Review the file and reselect the pack to continue.');
        }
        const png = image.split(',')[1];
        if (!png) throw new Error('The texture canvas did not return a PNG');
        if (png !== destination.expected) {
            textureTarget(destination, true);
            writeAtomic(file, png, 'base64');
            destination.expected = png;
        }
        session.pendingImage = null;
    }

    function toggleAutoSave() {
        if (!session.destination) throw new Error('Choose a resource pack first');
        session.autoSaveImage = session.autoSave ? null : canvasImage();
        session.autoSave = !session.autoSave;
        session.pendingImage = null;
        Blockbench.showQuickMessage('LivePaint auto-save ' + (session.autoSave ? 'enabled' : 'disabled'), 2500);
    }

    function poll() {
        try {
            const pick = readPick();
            if (pick && pick.closed) {
                if (session && session.id === pick.session) session = null;
            } else if (pick && pick.session !== seen) {
                seen = pick.session;
                openProject(pick);
            }
            if (!session || Project !== session.project || !session.texture.img
                    || !session.texture.img.complete || !session.texture.canvas) return;
            const image = canvasImage();
            if (session.lastImage !== null && session.lastImage !== image) {
                send(false, image);
            }
            session.lastImage = image;
            if (session.autoSave && session.autoSaveImage !== image) {
                session.autoSaveImage = image;
                session.pendingImage = image;
                session.saveAfter = Date.now() + AUTO_SAVE_DELAY;
            }
            if (session.autoSave && session.pendingImage && Date.now() >= session.saveAfter) {
                try {
                    saveToPack(session.pendingImage);
                } catch (error) {
                    session.autoSave = false;
                    session.pendingImage = null;
                    Blockbench.showQuickMessage('LivePaint auto-save paused. Check LivePaint: Status.', 4000);
                    throw error;
                }
            }
        } catch (error) {
            const message = String(error);
            if (lastError !== message) console.error('[AtelierCraft LivePaint]', message);
            lastError = message;
        }
    }

    function connect() {
        if (timer) return;
        fs.mkdirSync(directory, {recursive: true});
        const pick = readPick();
        seen = pick && pick.session;
        lastError = null;
        timer = setInterval(poll, 100);
        Blockbench.showQuickMessage('LivePaint connected. Pick a face in Minecraft.', 3000);
    }

    function disconnect() {
        clearInterval(timer);
        timer = null;
        session = null;
    }

    function action(id, name, click, condition) {
        const entry = new Action('ateliercraft_livepaint_' + id, {
            name, condition,
            click() {
                try {
                    click();
                } catch (error) {
                    lastError = String(error);
                    Blockbench.showMessageBox({title: 'AtelierCraft LivePaint', message: lastError});
                }
            }
        });
        actions.push(entry);
        MenuBar.addAction(entry, 'tools');
    }

    Plugin.register('ateliercraft_livepaint', {
        title: 'AtelierCraft LivePaint',
        author: 'Givler, zxterProxy',
        description: 'Paint block textures in Blockbench and preview the changes in Minecraft 1.7.10.',
        icon: 'brush',
        version: '1.1.0',
        min_version: '5.0.0',
        variant: 'desktop',
        onload() {
            fs = require('fs');
            path = require('path');
            directory = path.join(require('os').homedir(), '.minecraft-livepaint');
            const activeProject = () => !!session && Project === session.project;
            action('connect', 'LivePaint: Connect', connect);
            action('disconnect', 'LivePaint: Disconnect', disconnect);
            action('restore', 'LivePaint: Restore in Minecraft', () => {
                send(true);
                session = null;
            }, () => !!session);
            action('send', 'LivePaint: Send Now', () => {
                const image = canvasImage();
                send(false, image);
                session.lastImage = image;
                Blockbench.showQuickMessage('LivePaint update sent', 2500);
            }, activeProject);
            action('choose_pack', 'LivePaint: Choose Resource Pack…', choosePack, activeProject);
            action('save_to_pack', 'LivePaint: Save to Resource Pack', () => {
                saveToPack(canvasImage());
                Blockbench.showQuickMessage('Saved ' + session.destination.file, 3000);
            }, activeProject);
            action('autosave', 'LivePaint: Toggle Auto-Save to Resource Pack', toggleAutoSave, activeProject);
            action('save', 'LivePaint: Save PNG', () => {
                Blockbench.export({type: 'PNG Texture', extensions: ['png'], savetype: 'image',
                    name: session.texture.name.replace(/\.png$/i, ''), content: canvasImage()});
            }, activeProject);
            action('status', 'LivePaint: Status', () => {
                const canvas = session && session.texture.canvas;
                Blockbench.showMessageBox({title: 'AtelierCraft LivePaint', message: [
                    'Folder: ' + directory,
                    'Connected: ' + !!timer,
                    'Session: ' + (session ? session.id : 'none'),
                    'Project selected: ' + activeProject(),
                    'Canvas: ' + (canvas ? canvas.width + ' × ' + canvas.height : 'none'),
                    'Revision: ' + (session ? session.revision : 'none'),
                    'Resource pack target: ' + (session && session.destination ? session.destination.file : 'none'),
                    'Auto-save: ' + (session && session.autoSave ? 'on' : 'off'),
                    'Last error: ' + (lastError || 'none')
                ].join('\n')});
            });
            actions[0].click();
        },
        onunload() {
            disconnect();
            actions.splice(0).forEach(entry => entry.delete());
        }
    });
})();
