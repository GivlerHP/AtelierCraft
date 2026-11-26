(function () {
    'use strict';

    let fs, path, directory, timer, session, seen, lastError;
    const actions = [];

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
        session = {id: pick.session, project: Project, texture, size, revision: Date.now(), lastImage: null};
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

    function send(restore, image) {
        const update = {
            session: session.id,
            revision: session.revision + 1,
            restore,
            png: restore ? '' : image.split(',')[1]
        };
        const target = path.join(directory, 'update.json');
        const temporary = target + '.' + Date.now() + '-' + Math.random().toString(36).slice(2) + '.tmp';
        try {
            fs.writeFileSync(temporary, JSON.stringify(update), {encoding: 'utf8', flag: 'wx'});
            fs.renameSync(temporary, target);
        } catch (error) {
            if (fs.existsSync(temporary)) fs.unlinkSync(temporary);
            throw error;
        }
        session.revision = update.revision;
        lastError = null;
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
            if (session.lastImage !== null && session.lastImage !== image) send(false, image);
            session.lastImage = image;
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
        version: '1.0.0',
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
