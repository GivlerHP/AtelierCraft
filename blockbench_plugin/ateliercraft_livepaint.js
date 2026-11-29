(function () {
    'use strict';

    let fs, path, directory, timer, menu, seen, lastError;
    const actions = [];
    const sessions = new Map();
    const closing = new Set();
    const sessionId = /^[0-9a-f-]{36}$/i;
    const AUTO_SAVE_DELAY = 500;
    const messages = {
        description: ['Paint block textures in Blockbench and preview them in Minecraft 1.7.10.', 'Рисуйте текстуры блоков в Blockbench и смотрите результат в Minecraft 1.7.10.'],
        preview: ['Texture preview', 'Предпросмотр текстуры'],
        invalid: ['Invalid texture selection from Minecraft', 'Minecraft передал некорректную текстуру'],
        project: ['Could not create the LivePaint project', 'Не удалось создать проект LivePaint'],
        select: ['Select the active LivePaint project', 'Выберите активный проект LivePaint'],
        noSession: ['Select a LivePaint tab or pick a texture in Minecraft first.', 'Выберите вкладку LivePaint или сначала откройте текстуру из Minecraft.'],
        ended: ['The Minecraft session ended. Pick the face again to reconnect.', 'Сеанс Minecraft завершён. Снова выберите грань, чтобы подключиться.'],
        reference: ['Reference', 'Референс'],
        referenceOnly: ['This tab is a reference copy. Use the LivePaint key without the modifier to edit the game texture.', 'Это вкладка с копией для просмотра. Чтобы редактировать текстуру в игре, нажмите клавишу LivePaint без модификатора.'],
        loading: ['Wait for the LivePaint texture to load', 'Дождитесь загрузки текстуры LivePaint'],
        dimensions: ['Keep the original texture dimensions', 'Сохраните исходный размер текстуры'],
        symlink: ['Symbolic links are unsupported: ', 'Символические ссылки не поддерживаются: '],
        invalidPack: ['The enabled pack folder must contain pack.mcmeta', 'В папке включённого ресурспака нужен pack.mcmeta'],
        expectedFolder: ['Expected a folder at ', 'Ожидалась папка по пути '],
        replace: ['Cannot safely replace ', 'Не удалось безопасно заменить '],
        path: ['Minecraft did not provide a usable texture path. Update AtelierCraft and pick the face again.', 'Minecraft не передал корректный путь к текстуре. Обновите AtelierCraft и снова выберите грань.'],
        noPack: ['Enable a folder resource pack in Minecraft, then pick the face again.', 'Включите папочный ресурспак в Minecraft, затем снова выберите грань.'],
        archive: ['The highest-priority pack is an archive. Move an enabled folder pack above it: ', 'Верхний ресурспак — архив. Переместите выше него включённый папочный пак: '],
        conflict: ['The PNG changed on disk. Review it and pick the face again.', 'PNG изменился на диске. Проверьте файл и снова выберите грань.'],
        noPng: ['The texture canvas did not return a PNG', 'Холст не вернул PNG'],
        autoOn: ['LivePaint auto-save enabled', 'Автосохранение LivePaint включено'],
        autoOff: ['LivePaint auto-save disabled', 'Автосохранение LivePaint выключено'],
        autoPaused: ['LivePaint auto-save paused. Check LivePaint: Status.', 'Автосохранение приостановлено. Проверьте статус LivePaint.'],
        connected: ['LivePaint connected. Pick a block face or item in Minecraft.', 'LivePaint подключён. Выберите грань или предмет в Minecraft.'],
        connect: ['Connect', 'Подключить'], disconnect: ['Disconnect', 'Отключить'],
        restore: ['Restore in Minecraft', 'Восстановить в Minecraft'],
        send: ['Send Now', 'Отправить сейчас'], sent: ['LivePaint update sent', 'Правки LivePaint отправлены'],
        savePack: ['Save to Resource Pack', 'Сохранить в ресурспак'],
        auto: ['Toggle Auto-Save to Resource Pack', 'Переключить автосохранение в ресурспак'],
        save: ['Save PNG', 'Сохранить PNG'], saved: ['Saved ', 'Сохранено: '],
        status: ['Status', 'Статус'], folder: ['Folder', 'Папка'],
        connection: ['Connected', 'Подключение'], session: ['Session', 'Сеанс'],
        selected: ['Project selected', 'Проект выбран'], canvas: ['Canvas', 'Холст'],
        revision: ['Revision', 'Версия правки'], target: ['Resource pack target', 'Целевой ресурспак'],
        autosave: ['Auto-save', 'Автосохранение'], error: ['Last error', 'Последняя ошибка'],
        none: ['none', 'нет'], yes: ['yes', 'да'], on: ['on', 'вкл.'], off: ['off', 'выкл.']
    };

    function t(key) {
        const code = typeof Language !== 'undefined' && Language.code
            || (typeof settings !== 'undefined' && settings.language && settings.language.value) || 'en';
        return messages[key][/^ru(?:$|[-_])/i.test(code) ? 1 : 0];
    }

    function readPacket(name) {
        const file = path.join(directory, name);
        if (!fs.existsSync(file) || fs.statSync(file).size > 2000000) return null;
        return JSON.parse(fs.readFileSync(file, 'utf8'));
    }

    function openProject(pick) {
        const size = pick.width;
        if (typeof pick.session !== 'string' || typeof pick.name !== 'string'
                || typeof pick.png !== 'string' || !Number.isInteger(size)
                || size !== pick.height || size < 1 || size > 512) {
            throw new Error(t('invalid'));
        }
        newProject(Formats.java_block);
        if (!Project || Format.id !== 'java_block') throw new Error(t('project'));
        Project.name = (pick.reference ? t('reference') : 'AtelierCraft LivePaint') + ' - ' + pick.name;
        Project.texture_width = size;
        Project.texture_height = size;
        Project.box_uv = false;
        const texture = new Texture({name: pick.name.split(':').pop() + '.png', width: size, height: size});
        texture.fromDataURL('data:image/png;base64,' + pick.png).add(false);
        texture.uv_width = size;
        texture.uv_height = size;
        const preview = new Cube({name: t('preview'), from: [0, 0, 0], to: [16, 16, pick.item ? 0.01 : 16], box_uv: false}).init();
        for (const [side, face] of Object.entries(preview.faces)) {
            if (pick.item && side !== 'north' && side !== 'south') {
                face.texture = null;
                continue;
            }
            face.texture = texture.uuid;
            face.uv = [0, 0, size, size];
        }
        Canvas.updateAll();
        texture.select();
        const paintMode = Modes.paint || (Modes.options && Modes.options.paint);
        if (paintMode) paintMode.select();
        const session = {
            id: pick.session, project: Project, texture, size, revision: Date.now(), lastImage: null,
            destination: null, targetError: null, reference: !!pick.reference, live: !pick.reference,
            autoSave: false, pendingImage: null, saveAfter: 0
        };
        if (!session.reference) {
            try {
                session.destination = packDestination(pick);
            } catch (error) {
                session.targetError = error.message;
            }
        }
        sessions.set(session.id, session);
        Blockbench.showQuickMessage('LivePaint: ' + pick.name, 2500);
    }

    function currentSession() {
        return Array.from(sessions.values()).find(session => session.project === Project);
    }

    function canvasImage(session) {
        if (!session) throw new Error(t('noSession'));
        const canvas = session.texture.canvas;
        if (!canvas || !session.texture.img || !session.texture.img.complete) {
            throw new Error(t('loading'));
        }
        if (canvas.width !== session.size || canvas.height !== session.size) {
            throw new Error(t('dimensions'));
        }
        return canvas.toDataURL('image/png');
    }

    function requireLiveSession(session) {
        if (!session) throw new Error(t('noSession'));
        if (session.reference) throw new Error(t('referenceOnly'));
        if (!session.live) throw new Error(t('ended'));
    }

    function endSession(session) {
        if (!session) return;
        session.live = false;
        session.autoSave = false;
        session.pendingImage = null;
    }

    function writeAtomic(target, content, encoding, onReplaceDenied) {
        const temporary = target + '.' + Date.now() + '-' + Math.random().toString(36).slice(2) + '.tmp';
        try {
            fs.writeFileSync(temporary, content, {encoding, flag: 'wx'});
            try {
                fs.renameSync(temporary, target);
            } catch (error) {
                if (!onReplaceDenied || !['EPERM', 'EACCES', 'EBUSY'].includes(error.code)) throw error;
                onReplaceDenied();
                fs.unlinkSync(temporary);
            }
        } catch (error) {
            if (error.code !== 'EEXIST' && fs.existsSync(temporary)) fs.unlinkSync(temporary);
            throw error;
        }
    }

    function send(session, restore, image) {
        requireLiveSession(session);
        const update = {
            session: session.id,
            revision: session.revision + 1,
            restore,
            png: restore ? '' : image.split(',')[1]
        };
        writeAtomic(path.join(directory, 'update-' + session.id + '.json'), JSON.stringify(update), 'utf8');
        session.revision = update.revision;
    }

    function entry(file) {
        try {
            // Blockbench exposes readdirSync and statSync in its scoped filesystem.
            const parent = path.dirname(file);
            const name = path.basename(file);
            const items = fs.readdirSync(parent, {withFileTypes: true});
            const item = items.find(candidate => candidate.name === name)
                || (path.sep === '\\' && items.find(candidate => candidate.name.toLowerCase() === name.toLowerCase()));
            if (!item) return null;
            if (item.isSymbolicLink()) throw new Error(t('symlink') + file);
            return fs.statSync(file);
        } catch (error) {
            if (error.code === 'ENOENT') return null;
            throw error;
        }
    }

    function textureTarget(destination, createDirectories) {
        const pack = entry(destination.pack);
        const metadata = entry(path.join(destination.pack, 'pack.mcmeta'));
        if (!pack || !pack.isDirectory() || !metadata || !metadata.isFile()) {
            throw new Error(t('invalidPack'));
        }
        let folder = destination.pack;
        for (const segment of destination.parts.slice(0, -1)) {
            folder = path.join(folder, segment);
            const stat = entry(folder);
            if (stat && !stat.isDirectory()) throw new Error(t('expectedFolder') + folder);
            if (!stat && createDirectories) fs.mkdirSync(folder);
        }
        return destination.file;
    }

    function readExisting(file) {
        const stat = entry(file);
        if (!stat) return null;
        if (!stat.isFile() || stat.size > 16777216) throw new Error(t('replace') + file);
        return fs.readFileSync(file, 'base64');
    }

    function packDestination(pick) {
        const parts = typeof pick.texturePath === 'string' ? pick.texturePath.split('/') : [];
        if (parts[0] !== 'assets' || parts.length < 4 || !/\.png$/i.test(parts[parts.length - 1])
                || parts.some(part => !/^[a-z0-9_.-]+$/i.test(part) || part === '.' || part === '..')) {
            throw new Error(t('path'));
        }
        if (!pick.packName) throw new Error(t('noPack'));
        if (typeof pick.packFolder !== 'string' || !path.isAbsolute(pick.packFolder)) {
            throw new Error(t('archive') + pick.packName);
        }
        const pack = path.normalize(pick.packFolder);
        const destination = {pack, parts, file: path.join(pack, ...parts)};
        destination.expected = readExisting(textureTarget(destination, false));
        return destination;
    }

    function saveToPack(session, image) {
        requireLiveSession(session);
        const destination = session.destination;
        if (!destination) throw new Error(session.targetError || t('noPack'));
        const file = textureTarget(destination, false);
        if (readExisting(file) !== destination.expected) {
            throw new Error(t('conflict'));
        }
        const png = image.split(',')[1];
        if (!png) throw new Error(t('noPng'));
        if (png !== destination.expected) {
            textureTarget(destination, true);
            writeAtomic(file, png, 'base64', () => {
                // Windows can allow writing an existing file while denying its replacement.
                if (readExisting(textureTarget(destination, false)) !== destination.expected) {
                    throw new Error(t('conflict'));
                }
                fs.writeFileSync(file, png, {encoding: 'base64', flag: destination.expected === null ? 'wx' : 'w'});
            });
            destination.expected = png;
        }
        session.pendingImage = null;
    }

    function toggleAutoSave(session) {
        requireLiveSession(session);
        if (!session.destination) throw new Error(session.targetError || t('noPack'));
        session.autoSaveImage = session.autoSave ? null : canvasImage(session);
        session.autoSave = !session.autoSave;
        session.pendingImage = null;
        Blockbench.showQuickMessage(t(session.autoSave ? 'autoOn' : 'autoOff'), 2500);
    }

    function poll() {
        try {
            const index = readPacket('pick.json');
            if (index && index.event !== seen && Array.isArray(index.sessions)) reconcile(index);
        } catch (error) {
            report(error);
        }
        for (const session of sessions.values()) {
            try {
                if (session.live) updateSession(session);
            } catch (error) {
                report(error);
            }
        }
    }

    function reconcile(index) {
        const active = new Set(index.sessions.filter(id => typeof id === 'string' && sessionId.test(id)));
        for (const session of sessions.values()) {
            if (!active.has(session.id)) endSession(session);
            else if (!closing.has(session.id)) session.live = true;
        }
        for (const id of closing) if (!active.has(id)) closing.delete(id);
        for (const id of active) {
            if (sessions.has(id) || closing.has(id)) continue;
            const pick = readPacket('pick-' + id + '.json');
            if (pick && pick.session === id) openProject(pick);
        }
        const focused = sessions.get(index.focus);
        if (focused && focused.project !== Project && typeof focused.project.select === 'function') {
            focused.project.select();
        }
        if (index.reference && !sessions.has(index.reference.session)) openProject(index.reference);
        seen = index.event;
    }

    function report(error) {
        const message = String(error);
        if (lastError !== message) console.error('[AtelierCraft LivePaint]', message);
        lastError = message;
    }

    function closeProject({project}) {
        const session = Array.from(sessions.values()).find(entry => entry.project === project);
        if (!session) return;
        try {
            if (session.live) {
                send(session, true);
                closing.add(session.id);
            }
        } catch (error) {
            report(error);
        }
        sessions.delete(session.id);
    }

    function updateSession(session) {
        if (!session.texture.img || !session.texture.img.complete || !session.texture.canvas) return;
        const image = canvasImage(session);
        if (session.lastImage !== null && session.lastImage !== image) {
            send(session, false, image);
        }
        session.lastImage = image;
        if (session.autoSave && session.autoSaveImage !== image) {
            session.autoSaveImage = image;
            session.pendingImage = image;
            session.saveAfter = Date.now() + AUTO_SAVE_DELAY;
        }
        if (session.autoSave && session.pendingImage && Date.now() >= session.saveAfter) {
            try {
                saveToPack(session, session.pendingImage);
            } catch (error) {
                session.autoSave = false;
                session.pendingImage = null;
                Blockbench.showQuickMessage(t('autoPaused'), 4000);
                throw error;
            }
        }
    }

    function connect() {
        if (timer) return;
        fs.mkdirSync(directory, {recursive: true});
        const index = readPacket('pick.json');
        seen = index && index.event;
        lastError = null;
        timer = setInterval(poll, 100);
        Blockbench.showQuickMessage(t('connected'), 3000);
    }

    function disconnect() {
        clearInterval(timer);
        timer = null;
        for (const session of sessions.values()) endSession(session);
    }

    function action(id, name, click) {
        const entry = new Action('ateliercraft_livepaint_' + id, {
            name: t(name),
            click() {
                try {
                    click(currentSession());
                } catch (error) {
                    lastError = String(error);
                    Blockbench.showMessageBox({title: 'AtelierCraft LivePaint', message: lastError});
                }
            }
        });
        actions.push(entry);
    }

    Plugin.register('ateliercraft_livepaint', {
        title: 'AtelierCraft LivePaint',
        author: 'Givler, zxterProxy',
        description: t('description'),
        icon: 'brush',
        version: '1.4.0',
        min_version: '5.0.0',
        variant: 'desktop',
        onload() {
            fs = require('fs');
            path = require('path');
            directory = path.join(require('os').homedir(), '.minecraft-livepaint');
            action('connect', 'connect', connect);
            action('disconnect', 'disconnect', disconnect);
            action('restore', 'restore', session => {
                send(session, true);
                closing.add(session.id);
                endSession(session);
            });
            action('send', 'send', session => {
                const image = canvasImage(session);
                send(session, false, image);
                session.lastImage = image;
                Blockbench.showQuickMessage(t('sent'), 2500);
            });
            action('save_to_pack', 'savePack', session => {
                saveToPack(session, canvasImage(session));
                Blockbench.showQuickMessage(t('saved') + session.destination.file, 3000);
            });
            action('autosave', 'auto', toggleAutoSave);
            action('save', 'save', session => {
                const image = canvasImage(session);
                Blockbench.export({type: 'PNG Texture', extensions: ['png'], savetype: 'image',
                    name: session.texture.name.replace(/\.png$/i, ''), content: image});
            });
            action('status', 'status', session => {
                const canvas = session && session.texture.canvas;
                Blockbench.showMessageBox({title: 'AtelierCraft LivePaint', message: [
                    t('folder') + ': ' + directory,
                    t('connection') + ': ' + t(timer ? 'yes' : 'none'),
                    t('session') + ': ' + (session && session.live ? session.id : t('none')),
                    t('selected') + ': ' + t(session ? 'yes' : 'none'),
                    t('canvas') + ': ' + (canvas ? canvas.width + ' × ' + canvas.height : t('none')),
                    t('revision') + ': ' + (session ? session.revision : t('none')),
                    t('target') + ': ' + (session ? (session.destination ? session.destination.file : session.targetError) : t('none')),
                    t('autosave') + ': ' + t(session && session.autoSave ? 'on' : 'off'),
                    t('error') + ': ' + (lastError || t('none'))
                ].join('\n')});
            });
            menu = new BarMenu('ateliercraft_livepaint', actions.slice(), {name: 'LivePaint', icon: 'brush'});
            MenuBar.addMenu(menu, 'help');
            Blockbench.on('close_project', closeProject);
            actions[0].click();
        },
        onunload() {
            disconnect();
            Blockbench.removeListener('close_project', closeProject);
            sessions.clear();
            closing.clear();
            if (menu) {
                menu.delete();
                MenuBar.update();
                menu = null;
            }
            actions.splice(0).forEach(entry => entry.delete());
        }
    });
})();
