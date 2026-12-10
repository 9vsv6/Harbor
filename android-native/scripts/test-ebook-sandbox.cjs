// Verifies the PC sandbox's message protocol without Gradle, Android, or external dependencies.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const runtime = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/ebook/plugin-sandbox.js'), 'utf8');

function host(source) {
    const messages = [];
    const context = vm.createContext({ postMessage: value => messages.push(value), close() {} });
    vm.runInContext('self = globalThis;', context);
    vm.runInContext(runtime, context);
    const send = message => context.onmessage({ data: message });
    send({ type: 'init', source, config: {} });
    return { messages, send };
}
const fixture = `const plugin = {
    id: 'fixture', name: 'Fixture',
    popular(offset) { return [{id: String(offset), title: 'A book'}]; },
    search(query) { return [{id: 'search', title: query}]; },
    detail(id) { return {id, title: 'A book'}; },
    chapters() { return [{id: 'chapter', title: 'Chapter 1'}]; },
    async content() { const value = await harbor.http('https://example.com/chapter', {responseType:'json'}); return {text:value.story}; }
};`;
const flush = () => new Promise(resolve => setImmediate(resolve));

test('extension metadata exposes every ebook method needed by Android', () => {
    const instance = host(fixture);
    const ready = instance.messages.find(message => message.type === 'ready');
    assert.equal(ready.meta.id, 'fixture');
    assert.deepEqual(Array.from(ready.meta.methods), ['popular', 'search', 'detail', 'chapters', 'content']);
});

test('catalog calls preserve cursor arguments and result IDs', async () => {
    const instance = host(fixture);
    instance.send({type:'call', id:'call', method:'popular', args:[32]});
    await flush();
    const result = instance.messages.find(message => message.type === 'result');
    assert.equal(result.id, 'call');
    assert.equal(result.value[0].id, '32');
});

test('HTTP bridge replies resume chapter content and decode JSON', async () => {
    const instance = host(fixture);
    instance.send({type:'call', id:'call', method:'content', args:['chapter']});
    await flush();
    const request = instance.messages.find(message => message.type === 'http');
    assert.equal(request.payload.url, 'https://example.com/chapter');
    instance.send({type:'bridgeResult', id:request.id, ok:true, value:{status:200, ok:true, headers:{}, body:JSON.stringify({story:'A quiet harbor.'})}});
    await flush();
    const result = instance.messages.find(message => message.type === 'result');
    assert.equal(result.value.text, 'A quiet harbor.');
});

test('provider source receives no direct browser network or window globals', async () => {
    const instance = host(`const plugin={id:'fixture',name:'Fixture',content(){return [typeof fetch,typeof XMLHttpRequest,typeof window,typeof globalThis].join(',')}};`);
    instance.send({type:'call', id:'call', method:'content', args:[]});
    await flush();
    assert.equal(instance.messages.find(message => message.type === 'result').value, 'undefined,undefined,undefined,undefined');
});

test('a missing text method can be distinguished for pageUrls fallback', async () => {
    const instance = host(`const plugin={id:'fixture',name:'Fixture',pageUrls(){return []}};`);
    instance.send({type:'call', id:'call', method:'content', args:[]});
    await flush();
    assert.equal(instance.messages.find(message => message.type === 'error').error, 'no method: content');
});

function readerScript(book = true, gap = 16) {
    const source = fs.readFileSync(path.join(__dirname, '../app/src/main/java/app/harbor/android/ui/ebook/EbookText.kt'), 'utf8');
    return source.match(/<script>([\s\S]*?)<\/script>/)[1]
        .replaceAll('$book', String(book))
        .replaceAll('${prefs.doubleGap}', String(gap))
        .replaceAll('${progress.coerceIn(0f, 1f)}', '0')
        .replaceAll('${if (seekOffset >= 0) "harborFind($seekOffset);" else ""}', '');
}

test('generated reader JavaScript parses in both reader modes', () => {
    for (const mode of [true, false]) assert.doesNotThrow(() => new vm.Script(readerScript(mode)));
});

test('book pagination advances by the viewport and reports chapter boundaries', async () => {
    const events = [];
    const viewport = {clientWidth:800,clientHeight:600,scrollHeight:600,scrollTop:0,addEventListener(){}};
    const flow = {scrollWidth:2400,style:{}};
    const text = {textContent:'A chapter',contains(){return true}};
    const context = vm.createContext({
        document:{getElementById:id=>({viewport,flow,text})[id],addEventListener(){},fonts:{ready:Promise.resolve()},images:[]},
        HarborReader:{position:value=>events.push(['position',value]),edge:value=>events.push(['edge',value]),turnSound(){}},
        requestAnimationFrame:fn=>fn(), addEventListener(){},
    });
    vm.runInContext('window = globalThis;', context);
    vm.runInContext(readerScript(), context);
    await flush();
    context.harborTurn(1);
    assert.equal(flow.style.transform, 'translateX(-800px)');
    assert.equal(events.at(-1)[1], .5);
    context.harborTurn(1);
    assert.equal(flow.style.transform, 'translateX(-1600px)');
    context.harborTurn(1);
    assert.deepEqual(events.at(-1), ['edge',1]);
});

test('scroll paging reaches the last passage before crossing into the next chapter', async () => {
    const events=[];
    const viewport={clientWidth:800,clientHeight:600,scrollHeight:2000,scrollTop:0,addEventListener(){},scrollTo(value){this.scrollTop=value.top}};
    const flow={scrollWidth:800,style:{}};
    const text={textContent:'A chapter'};
    const context=vm.createContext({
        document:{getElementById:id=>({viewport,flow,text})[id],addEventListener(){},fonts:{ready:Promise.resolve()},images:[]},
        HarborReader:{position(){},edge:value=>events.push(value),turnSound(){}},
        requestAnimationFrame:fn=>fn(),addEventListener(){},
    });
    vm.runInContext('window = globalThis;',context);
    vm.runInContext(readerScript(false),context);
    await flush();
    viewport.scrollTop=1300;
    context.harborTurn(1);
    assert.equal(viewport.scrollTop,1400);
    assert.equal(events.length,0);
    context.harborTurn(1);
    assert.deepEqual(events,[1]);
});
