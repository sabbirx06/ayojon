import {test} from 'node:test';
import assert from 'node:assert/strict';
import {Window} from 'happy-dom';
import {readFileSync} from 'node:fs';

// Stands in for heat-map.js, so these tests need neither Leaflet nor map images.
function fakeMap() {
  const calls = {drawn:[], focused:[], removed:0};
  const draw = (container, locations, options) => {
    calls.drawn.push({container, locations, options});
    return {focus:i=>calls.focused.push(i), remove:()=>calls.removed++};
  };
  return {calls, loadHeatMap:async()=>draw, draw};
}

async function setup(request, loadHeatMap = fakeMap().loadHeatMap) {
  const window = new Window({url:'http://localhost/'});
  globalThis.document = window.document;
  const {createInsights} = await import('../../main/resources/static/assets/js/insights.js');
  document.body.innerHTML = '<div id="map"></div><div id="picks"></div>';
  let user = {id:7};
  const ui = createInsights({map:document.querySelector('#map'), picks:document.querySelector('#picks'), request, loadHeatMap, getUser:()=>user});
  return {ui, window, logout:()=>{user=null;ui.sessionChanged();}, $:s=>document.querySelector(s)};
}

test('HTML mounts stay inside their routed views and app loads the integration', () => {
  const window = new Window();
  const {document} = window;
  document.body.innerHTML = readFileSync('src/main/resources/static/index.html','utf8');
  assert.equal(document.querySelector('#recommended-events').closest('.view-panel').id,'discover-view');
  assert.equal(document.querySelector('#attendance-heat-map').closest('.view-panel').id,'profile-view');
  assert.equal(document.querySelector('#attendance-analytics-container').closest('.view-panel').id,'profile-view');
  assert.equal(document.querySelector('#attendance-trend-chart').closest('.view-panel').id,'profile-view');
  assert.equal(document.querySelector('#attendance-trend-subtitle').closest('.view-panel').id,'profile-view');
  assert.match(readFileSync('src/main/resources/static/app.js','utf8'),/import '\.\/assets\/js\/insights-wiring\.js'/);
});

test('Discover renders bookmark-based recommendations as escaped event links', async () => {
  const {$,ui,window} = await setup(async path => {
    assert.equal(path,'/api/insights/recommendations');
    return [{id:42,title:'Jazz <script>',category:'Music',area:'Dhaka',venueName:'Hall',price:0,posterUrl:'javascript:alert(1)',startTime:'2026-12-08T18:00:00'}];
  });
  await ui.navigate('discover');
  assert.equal($('#picks a').getAttribute('href'),'#event-detail?id=42');
  assert.equal($('#picks [data-bookmark="42"]').getAttribute('aria-pressed'),'false');
  assert.match($('#picks').textContent,/Jazz <script>/);
  assert.equal($('#picks script'),null);
  assert.equal($('#picks img'),null);
  await window.happyDOM.close();
});

test('empty/error states, radius changes, logout and late requests stay honest', async () => {
  let resolve;
  const pending = new Promise(r=>resolve=r);
  let env = await setup(()=>pending);
  const request = env.ui.navigate('discover');
  assert.match(env.$('#picks').textContent,/Loading/);
  env.logout();
  resolve([{id:8,title:'Private old pick'}]);
  await request;
  assert.equal(env.$('#picks').textContent,'');
  assert.equal(env.$('#map').textContent,'');
  await env.window.happyDOM.close();

  env = await setup(async()=>[]);
  await env.ui.navigate('discover');
  assert.match(env.$('#picks').textContent,/Save events/);
  await env.ui.navigate('profile');
  assert.match(env.$('#map').textContent,/No attendance locations/);
  await env.window.happyDOM.close();

  env = await setup(async()=>{throw new Error('database internal details');});
  await env.ui.navigate('discover');
  assert.match(env.$('#picks').textContent,/could not be loaded/);
  assert.doesNotMatch(env.$('#picks').textContent,/internal/);
  await env.ui.navigate('profile');
  assert.match(env.$('#map').textContent,/could not be loaded/);
  await env.window.happyDOM.close();
});

test('the map groups check-ins by place, skips unlocated events and escapes titles', async () => {
  let calls = 0;
  const {calls:mapCalls, loadHeatMap} = fakeMap();
  const {$,ui,window} = await setup(async()=>{calls++;return [
    {eventId:1,title:'Music <night>',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1},
    {eventId:2,title:'Art',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1},
    {eventId:3,title:'Unlocated',area:'C',latitude:null,longitude:null,checkInCount:1},
    {eventId:4,title:'Far',area:'Uttara',latitude:23.87,longitude:90.39,checkInCount:1}
  ];}, loadHeatMap);
  await ui.navigate('profile');
  assert.equal(calls,1);
  assert.deepEqual(mapCalls.drawn[0].locations.map(place=>[place.area,place.count]),[['Gulshan',2],['Uttara',1]]);
  assert.equal(mapCalls.drawn[0].container,$('[data-chart]'));
  assert.equal($('[data-locations]').children.length,2);
  assert.match($('[data-locations]').children[0].textContent,/2 check-ins/);
  assert.equal($('[data-locations]').children[0].querySelectorAll('a').length,2);
  assert.match($('#map').textContent,/3 attended events at 2 locations/);
  assert.match($('#map').textContent,/Music <night>/);
  assert.equal($('#map night'),null);
  assert.equal($('#map a').getAttribute('href'),'#event-detail?id=1');
  $('[data-place="1"]').click();
  assert.deepEqual(mapCalls.focused,[1]);
  mapCalls.drawn[0].options.onTileError();
  assert.match($('[data-map-status]').textContent,/images could not be loaded/);
  await ui.navigate('events');
  assert.equal(mapCalls.removed,1);
  await window.happyDOM.close();
});

test('places stay listed if the map library fails, and a map that loads after logout is not drawn', async () => {
  const rows = [{eventId:1,title:'Private event',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1}];
  let env = await setup(async()=>rows, async()=>{throw new Error('library internals');});
  await env.ui.navigate('profile');
  assert.match(env.$('[data-map-status]').textContent,/could not be loaded/);
  assert.doesNotMatch(env.$('#map').textContent,/internals/);
  assert.equal(env.$('[data-locations]').children.length,1);
  await env.window.happyDOM.close();

  let resolve;
  const {calls, draw} = fakeMap();
  env = await setup(async()=>rows, ()=>new Promise(r=>resolve=r));
  const nav = env.ui.navigate('profile');
  while (!resolve) await new Promise(r=>setImmediate(r));
  env.logout();
  resolve(draw);
  await nav;
  assert.equal(calls.drawn.length,0);
  assert.equal(env.$('#map').textContent,'');
  await env.window.happyDOM.close();
});

test('one check-in stays cool and repeat visits heat up', async () => {
  const window = new Window({url:'http://localhost/'});
  const saved = Object.fromEntries(['window','document'].map(key=>[key,globalThis[key]]));
  Object.assign(globalThis,{window,document:window.document});
  try {
    const {heatStrength} = await import('../../main/resources/static/assets/js/heat-map.js');
    assert.equal(heatStrength(1,1),.35);
    assert.ok(heatStrength(2,2)<.6);
    assert.equal(heatStrength(5,5),1);
    assert.equal(heatStrength(20,20),1);
  } finally {
    Object.assign(globalThis,saved);
    await window.happyDOM.close();
  }
});

async function setupWithAnalytics(request) {
  const window = new Window({url:'http://localhost/'});
  globalThis.document = window.document;
  const {createInsights} = await import('../../main/resources/static/assets/js/insights.js');
  document.body.innerHTML = '<div id="map"></div><div id="picks"></div><div id="analytics"></div><span id="trend-sub"></span><div id="trend"></div>';
  let user = {id:7};
  const ui = createInsights({
    map:document.querySelector('#map'),
    picks:document.querySelector('#picks'),
    analytics:document.querySelector('#analytics'),
    trend:document.querySelector('#trend'),
    trendSubtitle:document.querySelector('#trend-sub'),
    request,
    loadHeatMap:fakeMap().loadHeatMap,
    getUser:()=>user
  });
  return {ui, window, logout:()=>{user=null;ui.sessionChanged();}, $:s=>document.querySelector(s)};
}

test('profile renders personal attendance analytics, ranked breakdowns, and monthly trend chart with escaping', async () => {
  const {$,ui,window} = await setupWithAnalytics(async path => {
    if (path === '/api/insights/heatmap') return [];
    if (path === '/api/insights/analytics') return {
      totalAttended: 4,
      topCategories: [{name:'Music & <Arts>', count:3}, {name:'Tech', count:1}],
      topAreas: [{name:'Gulshan', count:2}, {name:'Banani', count:2}],
      monthlyTrends: [{month:'2026-10', count:1}, {month:'2026-11', count:3}]
    };
    throw new Error(`Unexpected path ${path}`);
  });
  await ui.navigate('profile');
  assert.match($('#analytics').textContent, /4/);
  assert.match($('#analytics').textContent, /Music & <Arts>/);
  assert.equal($('#analytics Arts'), null);
  assert.match($('#analytics').textContent, /Gulshan/);
  assert.equal(document.querySelectorAll('#trend svg.trend-chart .trend-bar').length, 2);
  assert.match($('#trend').textContent, /Oct 2026/);
  assert.match($('#trend').textContent, /Nov 2026/);
  assert.match($('#trend .trend-summary').textContent, /Peak month: Nov 2026 \(3 check-ins\)/);
  assert.equal($('#trend-sub').textContent, 'Oct 2026 – Nov 2026');
  await window.happyDOM.close();
});

test('personal analytics handles empty state, partial errors, and logout race safely', async () => {
  let env = await setupWithAnalytics(async path => path.endsWith('/heatmap') ? [] : {
    totalAttended: 0, topCategories: [], topAreas: [], monthlyTrends: []
  });
  await env.ui.navigate('profile');
  assert.match(env.$('#analytics').textContent, /No check-ins yet/);
  assert.match(env.$('#trend').textContent, /No monthly check-ins yet/);
  assert.equal(env.$('#trend svg'), null);
  await env.window.happyDOM.close();

  env = await setupWithAnalytics(async path => {
    if (path.endsWith('/heatmap')) return [{eventId:1,title:'Event',area:'Dhaka',latitude:23.79,longitude:90.41,checkInCount:1}];
    throw new Error('database internal error');
  });
  await env.ui.navigate('profile');
  assert.equal(env.$('[data-locations]').children.length, 1);
  assert.match(env.$('#analytics').textContent, /could not be loaded/);
  assert.doesNotMatch(env.$('#analytics').textContent, /internal/);
  assert.match(env.$('#trend').textContent, /could not be loaded/);
  await env.window.happyDOM.close();

  let resolveAnalytics;
  env = await setupWithAnalytics(path => path.endsWith('/heatmap') ? Promise.resolve([]) : new Promise(r => resolveAnalytics = r));
  const nav = env.ui.navigate('profile');
  env.logout();
  resolveAnalytics({totalAttended:9, topCategories:[{name:'Secret',count:9}], topAreas:[], monthlyTrends:[{month:'2026-12',count:9}]});
  await nav;
  assert.doesNotMatch(env.$('#analytics').textContent, /Secret/);
  assert.match(env.$('#analytics').textContent, /Log in to see your attendance stats/);
  assert.equal(env.$('#trend svg'), null);
  await env.window.happyDOM.close();
});
