import {test} from 'node:test';
import assert from 'node:assert/strict';
import {Window} from 'happy-dom';
import {readFileSync} from 'node:fs';

async function setup(request) {
  const window = new Window({url:'http://localhost/'});
  globalThis.document = window.document;
  const {createInsights} = await import('../../main/resources/static/assets/js/insights.js');
  document.body.innerHTML = '<div id="map"></div><div id="picks"></div>';
  let user = {id:7};
  const ui = createInsights({map:document.querySelector('#map'), picks:document.querySelector('#picks'), request, getUser:()=>user});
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

test('radial map filters by distance and recentres without another request', async () => {
  let calls=0;
  const env = await setup(async()=>{calls++;return [
    {eventId:1,title:'Near',area:'A',latitude:23.79,longitude:90.41,checkInCount:1},
    {eventId:2,title:'Far',area:'B',latitude:24.2,longitude:90.41,checkInCount:1},
    {eventId:3,title:'Unlocated',area:'C',latitude:null,longitude:null,checkInCount:1}
  ];});
  await env.ui.navigate('profile');
  assert.equal(env.$('[data-locations]').children.length,1);
  env.$('[data-radius]').value='100';
  env.$('[data-radius]').dispatchEvent(new env.window.Event('change'));
  assert.equal(env.$('[data-locations]').children.length,2);
  env.$('[data-centre]').value='1';
  env.$('[data-radius]').value='5';
  env.$('[data-centre]').dispatchEvent(new env.window.Event('change'));
  assert.match(env.$('[data-locations]').textContent,/Far/);
  assert.doesNotMatch(env.$('[data-locations]').textContent,/Near/);
  assert.equal(calls,1);
  await env.window.happyDOM.close();
});

test('map controls keep units inside options and pair numbered locations with the chart', async () => {
  const {$,ui,window} = await setup(async()=>[
    {eventId:1,title:'First event',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1},
    {eventId:2,title:'Second event',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1}
  ]);
  await ui.navigate('profile');
  assert.deepEqual([...$('select[data-radius]').options].map(o=>o.textContent),['5 km','10 km','25 km','50 km','100 km']);
  assert.equal($('[data-radius]').closest('label').querySelector('.field-label').textContent,'Radius');
  assert.ok($('.attendance-map-layout > [data-chart]'));
  assert.ok($('.attendance-map-layout [data-locations]'));
  assert.equal($('[data-locations]').children.length,1);
  assert.equal($('[data-locations] .map-location-number').textContent,'1');
  assert.equal($('[data-locations]').querySelectorAll('a').length,2);
  assert.ok($('radialGradient'));
  assert.match($('[data-locations]').textContent,/2 check-ins/);
  await window.happyDOM.close();
});

test('nearby location labels do not overlap even when their heat halos do', async () => {
  const {$,ui,window} = await setup(async()=>[
    {eventId:1,title:'First',area:'A',latitude:23.79,longitude:90.41,checkInCount:1},
    {eventId:2,title:'Second',area:'B',latitude:23.7905,longitude:90.4105,checkInCount:1}
  ]);
  await ui.navigate('profile');
  const markers=[...document.querySelectorAll('.radial-marker')].map(marker=>{
    const transform=marker.parentNode.getAttribute('transform').match(/[-\d.]+/g).map(Number);
    return {x:transform[0]+Number(marker.getAttribute('cx')),y:transform[1]+Number(marker.getAttribute('cy'))};
  });
  assert.equal(markers.length,2);
  const svg=$('.radial-map').innerHTML;
  assert.ok(svg.lastIndexOf('data-hotspot')<svg.indexOf('class="radial-marker"'),'all heat halos must be behind every numbered marker');
  assert.ok(Math.hypot(markers[0].x-markers[1].x,markers[0].y-markers[1].y)>=24);
  await window.happyDOM.close();
});

test('dense location clusters never fall back to overlapping numbered labels', async () => {
  const {ui,window} = await setup(async()=>Array.from({length:100},(_,i)=>({
    eventId:i+1,title:`Event ${i+1}`,area:'Dense neighbourhood',latitude:23.79+i*.00011,longitude:90.41,checkInCount:1
  })));
  await ui.navigate('profile');
  const markers=[...document.querySelectorAll('.radial-marker')].map(marker=>{
    const position=marker.parentNode.getAttribute('transform').match(/[-\d.]+/g).map(Number);
    return {x:position[0]+Number(marker.getAttribute('cx')),y:position[1]+Number(marker.getAttribute('cy'))};
  });
  assert.ok(markers.length>0);
  for(let i=0;i<markers.length;i++)for(let j=0;j<i;j++)
    assert.ok(Math.hypot(markers[i].x-markers[j].x,markers[i].y-markers[j].y)>=24-1e-9,`Labels ${i+1} and ${j+1} overlap`);
  assert.equal(document.querySelectorAll('.map-location').length,100);
  if(markers.length<100)assert.match(document.querySelector('[data-map-status]').textContent,/labels hidden/);
  await window.happyDOM.close();
});

test('profile shows real radial hotspots and a radius control, not fake attendance', async () => {
  const {$,ui,window} = await setup(async () => [
    {eventId:1,title:'Music <night>',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1},
    {eventId:2,title:'Art',area:'Gulshan',latitude:23.79,longitude:90.41,checkInCount:1}
  ]);
  await ui.navigate('profile');
  assert.equal($('svg').getAttribute('aria-label'), 'Attendance locations within 25 km');
  assert.equal($('circle[data-hotspot]').getAttribute('data-count'), '2');
  assert.equal($('select[data-radius]').value,'25');
  assert.match($('#map').textContent,/Music <night>/);
  assert.equal($('#map night'),null);
  assert.equal($('#map a').getAttribute('href'),'#event-detail?id=1');
  await window.happyDOM.close();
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
  assert.ok(env.$('#map svg'));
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
