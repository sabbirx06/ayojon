import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {Window} from 'happy-dom';

// Import the real integration, auth module and app HTML; only the HTTP transport is stubbed.
test('insights wiring handles session restoration, routed views and account changes', async () => {
  const browser = new Window({url:'http://localhost/#discover'});
  const saved = Object.fromEntries(['window','document','location','CustomEvent','fetch'].map(key=>[key,globalThis[key]]));
  Object.assign(globalThis,{window:browser,document:browser.document,location:browser.location,CustomEvent:browser.CustomEvent});
  document.body.innerHTML=readFileSync('src/main/resources/static/index.html','utf8');
  let account={id:1,name:'One',email:'one@example.invalid',role:'USER'};
  const requests=[];
  globalThis.fetch=async path=>{
    requests.push(path);
    const data=path==='/api/auth/me' ? {authenticated:!!account,user:account}
      : path==='/api/insights/recommendations' ? [{id:account.id,title:`Pick ${account.id}`,category:'Music',startTime:'2099-01-01T18:00:00'}]
      : path==='/api/insights/heatmap' ? [{eventId:1,title:'My check-in',area:'Dhaka',latitude:23.79,longitude:90.41,checkInCount:1}]
      : path==='/api/insights/analytics' ? {
          totalAttended: account.id === 1 ? 2 : 5,
          topCategories: [{name: account.id === 1 ? 'Music' : 'Theatre', count: account.id === 1 ? 2 : 5}],
          topAreas: [{name: 'Dhaka', count: account.id === 1 ? 2 : 5}],
          monthlyTrends: [{month: account.id === 1 ? '2026-11' : '2026-12', count: account.id === 1 ? 2 : 5}]
        }
      : null;
    assert.notEqual(data,null,`Unexpected request ${path}`);
    return new Response(JSON.stringify(data),{status:200,headers:{'Content-Type':'application/json'}});
  };
  try {
    const auth=await import('../../main/resources/static/assets/js/auth.js');
    await import('../../main/resources/static/assets/js/insights-wiring.js');
    const navigate=view=>document.dispatchEvent(new CustomEvent('ayojon:viewchange',{detail:{view}}));
    const flush=()=>new Promise(resolve=>setImmediate(resolve));
    async function restore() {
      const ready=new Promise(resolve=>document.addEventListener('ayojon:sessionready',resolve,{once:true}));
      auth.initAuth(); await ready; await flush();
    }
    navigate('discover');
    assert.deepEqual(requests,[]);
    await restore();
    assert.match(document.querySelector('#recommended-events').textContent,/Pick 1/);
    const before=requests.filter(path=>path==='/api/insights/recommendations').length;
    document.dispatchEvent(new CustomEvent('ayojon:bookmarkschange'));
    await new Promise(resolve=>setTimeout(resolve,220));
    assert.equal(requests.filter(path=>path==='/api/insights/recommendations').length,before+1);
    navigate('profile'); await flush();
    assert.ok(document.querySelector('#attendance-heat-map [data-locations]'));
    assert.match(document.querySelector('#attendance-analytics-container').textContent,/Music/);
    assert.ok(document.querySelector('#attendance-trend-chart svg.trend-chart'));
    assert.equal(document.querySelector('#recommended-events').textContent,'');
    navigate('events'); await flush();
    assert.equal(document.querySelector('#attendance-heat-map').textContent,'');
    assert.equal(document.querySelector('#attendance-trend-chart svg'),null);
    navigate('discover'); await flush();
    account={id:2,name:'Two',email:'two@example.invalid',role:'USER'};
    await restore();
    assert.match(document.querySelector('#recommended-events').textContent,/Pick 2/);
    assert.doesNotMatch(document.querySelector('#recommended-events').textContent,/Pick 1/);
    navigate('profile'); await flush();
    assert.match(document.querySelector('#attendance-analytics-container').textContent,/Theatre/);
    assert.doesNotMatch(document.querySelector('#attendance-analytics-container').textContent,/Music/);
    account=null;
    await restore();
    assert.equal(document.querySelector('#recommended-events').textContent,'');
    assert.equal(document.querySelector('#attendance-heat-map').textContent,'');
    assert.equal(document.querySelector('#attendance-trend-chart svg'),null);
  } finally {
    Object.assign(globalThis,saved);
    await browser.happyDOM.close();
  }
});
