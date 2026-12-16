const API = '/api';
const destinations = [
  {id:'goa',name:'Goa',region:'India · Beaches',image:'https://images.unsplash.com/photo-1512343879784-a960bf40e7f2?auto=format&fit=crop&w=900&q=85',description:'Golden beaches and laid-back days.'},
  {id:'manali',name:'Manali',region:'India · Mountains',image:'https://images.unsplash.com/photo-1626621341517-bbf3d9990a23?auto=format&fit=crop&w=900&q=85',description:'Mountain air and scenic escapes.'},
  {id:'jaipur',name:'Jaipur',region:'India · Heritage',image:'https://images.unsplash.com/photo-1599661046827-dacff0c0f09a?auto=format&fit=crop&w=900&q=85',description:'Colourful streets and royal history.'},
  {id:'kerala',name:'Kerala',region:'India · Backwaters',image:'https://images.unsplash.com/photo-1602216056096-3b40cc0c9944?auto=format&fit=crop&w=900&q=85',description:'Quiet backwaters and lush greenery.'},
  {id:'varanasi',name:'Varanasi',region:'India · Culture',image:'https://images.unsplash.com/photo-1561361513-2d000a50f0dc?auto=format&fit=crop&w=900&q=85',description:'Riverside views and timeless culture.'},
  {id:'ooty',name:'Ooty',region:'India · Hills',image:'https://images.unsplash.com/photo-1597074866923-dc0589150358?auto=format&fit=crop&w=900&q=85',description:'Cool weather and green hill views.'},
  {id:'agra',name:'Agra',region:'India · Landmark',image:'https://images.unsplash.com/photo-1564507592333-c60657eea523?auto=format&fit=crop&w=900&q=85',description:'A memorable visit to the Taj Mahal.'},
  {id:'darjeeling',name:'Darjeeling',region:'India · Tea gardens',image:'https://images.unsplash.com/photo-1544735716-392fe2489ffa?auto=format&fit=crop&w=900&q=85',description:'Tea gardens and Himalayan scenery.'}
];
const packages = [
  {name:'Coastal Escape',tag:'Beach break',days:'3 days',description:'A relaxed break with beach time, local food and beautiful sunsets.',price:'From ₹4,999',destination:'Goa'},
  {name:'Mountain Pause',tag:'Nature',days:'4 days',description:'Slow down among mountain views, fresh air and peaceful walks.',price:'From ₹7,499',destination:'Manali'},
  {name:'Royal Weekend',tag:'Culture',days:'2 days',description:'Discover historic streets, local crafts and colourful architecture.',price:'From ₹3,999',destination:'Jaipur'}
];
let currentUser = null;
let authToken = sessionStorage.getItem('travelMateToken') || null;
const $ = (selector) => document.querySelector(selector);
const $$ = (selector) => [...document.querySelectorAll(selector)];
function escapeHtml(value=''){return String(value).replace(/[&<>"']/g,ch=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]));}
function showToast(message){const toast=$('#toast');toast.textContent=message;toast.classList.add('show');clearTimeout(showToast.timer);showToast.timer=setTimeout(()=>toast.classList.remove('show'),2800);}
async function api(path, options={}){
  const headers={'Content-Type':'application/x-www-form-urlencoded;charset=UTF-8',...(options.headers||{})};
  if(authToken) headers.Authorization=`Bearer ${authToken}`;
  const response=await fetch(API+path,{...options,headers});
  const data=await response.json().catch(()=>({message:'Unexpected server response'}));
  if(!response.ok) throw new Error(data.message||'Something went wrong');
  return data;
}
function formBody(form){return new URLSearchParams(new FormData(form)).toString();}
function renderDestinations(){
  $('#destinationGrid').innerHTML=destinations.slice(0,4).map((d,i)=>`<article class="destination-card"><div class="destination-photo"><img src="${d.image}" alt="${escapeHtml(d.name)} landscape" loading="lazy"><span class="destination-number">0${i+1}</span></div><div class="destination-info"><div><h3>${d.name}</h3><p>${d.region}</p></div><a class="circle-arrow" href="#planner" data-destination="${d.name}" aria-label="Plan a trip to ${d.name}">↗</a></div></article>`).join('');
  const fromSelect = $('#tripFrom');
const destSelect = $('#tripDestination');

function populateCities() {
  fromSelect.innerHTML = '<option value="">Choose a City</option>' +
    destinations.map(d => `<option value="${escapeHtml(d.name)}">${escapeHtml(d.name)}</option>`).join('');
  updateDestinationOptions();
}

function updateDestinationOptions() {
  const selectedFrom = fromSelect.value;
  const currentDest = destSelect.value;

  destSelect.innerHTML = '<option value="">Choose a City</option>' +
    destinations
      .filter(d => d.name !== selectedFrom)
      .map(d => `<option value="${escapeHtml(d.name)}">${escapeHtml(d.name)}</option>`)
      .join('');

  // Keep the previously chosen destination if it isn't the newly selected "From" city
  if (currentDest && currentDest !== selectedFrom) {
    destSelect.value = currentDest;
  }
}

fromSelect.addEventListener('change', updateDestinationOptions);
populateCities();
  $$('.circle-arrow').forEach(a=>a.addEventListener('click',()=>{$('#tripDestination').value=a.dataset.destination;}));
}
function renderPackages(){ $('#packageGrid').innerHTML=packages.map(p=>`<article class="package-card"><div class="package-top"><span class="package-tag">${p.tag}</span><span class="package-days">${p.days}</span></div><h3>${p.name}</h3><p>${p.description}</p><div class="package-bottom"><strong>${p.price}</strong><button type="button" data-package="${p.destination}">Explore package ↗</button></div></article>`).join('');$$('[data-package]').forEach(b=>b.addEventListener('click',()=>{ $('#tripDestination').value=b.dataset.package;location.hash='#planner';})); }
function openAuth(mode='login'){ $('#authModal').classList.remove('hidden');setAuthMode(mode); }
function closeAuth(){ $('#authModal').classList.add('hidden'); }
function setAuthMode(mode){$$('.auth-tab').forEach(t=>t.classList.toggle('active',t.dataset.auth===mode));$('#loginForm').classList.toggle('hidden',mode!=='login');$('#registerForm').classList.toggle('hidden',mode!=='register');}
function updateAuthUI(){const logged=!!currentUser;$('#loginOpen').classList.toggle('hidden',logged);$('#registerOpen').classList.toggle('hidden',logged);$('#logoutBtn').classList.toggle('hidden',!logged);$('#accountArea').classList.toggle('hidden',!logged);$('.auth-link').textContent=logged?'My trips':'My trips';if(logged){$('#welcomeName').textContent=currentUser.name.split(' ')[0];}}
async function loadAccount(){if(!currentUser)return;try{const [profile,trips,bookings,items]=await Promise.all([api('/profile'),api('/trips'),api('/bookings'),api('/itinerary')]);currentUser=profile.user;updateAuthUI();$('#profileForm [name="name"]').value=currentUser.name||'';$('#profileForm [name="email"]').value=currentUser.email||'';$('#profileForm [name="phone"]').value=currentUser.phone||'';renderRecords('#myTripsList',trips.items,'trip');renderRecords('#bookingList',bookings.items,'booking');renderRecords('#itineraryList',items.items,'itinerary');}catch(e){showToast(e.message);}}
function renderRecords(selector,items,type){const el=$(selector);if(!items||!items.length){el.innerHTML='<div class="empty-state">Nothing here yet. Add your first item to get started.</div>';return;}el.innerHTML=items.map(item=>{let title='',details='';if(type==='trip'){title=item.destination;details=`${item.startDate} to ${item.endDate} · ${item.travellers} traveller(s) · ${item.travelStyle}${item.notes?' · '+item.notes:''}`;}else if(type==='booking'){title=item.service;details=`Reference: ${item.reference||'Not added'} · Added ${item.createdAt}`;}else{title=item.activity;details=`${item.day}`;}return `<div class="record-card"><div><h4>${escapeHtml(title)}</h4><p>${escapeHtml(details)}</p></div><button data-delete="${type}" data-id="${item.id}">Remove</button></div>`;}).join('');el.querySelectorAll('[data-delete]').forEach(btn=>btn.addEventListener('click',()=>deleteRecord(btn.dataset.delete,btn.dataset.id)));}
async function deleteRecord(type,id){try{const endpoint=type==='itinerary'?'itinerary':`${type}s`;await api(`/${endpoint}/${id}`,{method:'DELETE'});showToast('Item removed.');loadAccount();}catch(e){showToast(e.message);}}
$('#loginOpen').addEventListener('click',()=>openAuth('login'));$('#registerOpen').addEventListener('click',()=>openAuth('register'));$('#modalClose').addEventListener('click',closeAuth);$('#authModal').addEventListener('click',e=>{if(e.target.id==='authModal')closeAuth();});$$('.auth-tab').forEach(t=>t.addEventListener('click',()=>setAuthMode(t.dataset.auth)));
$('#loginForm').addEventListener('submit',async e=>{e.preventDefault();try{const result=await api('/login',{method:'POST',body:formBody(e.currentTarget)});authToken=result.token;sessionStorage.setItem('travelMateToken',authToken);currentUser=result.user;closeAuth();updateAuthUI();await loadAccount();showToast('You are logged in.');}catch(err){showToast(err.message);}});
$('#registerForm').addEventListener('submit',async e=>{e.preventDefault();try{const result=await api('/register',{method:'POST',body:formBody(e.currentTarget)});authToken=result.token;sessionStorage.setItem('travelMateToken',authToken);currentUser=result.user;e.currentTarget.reset();closeAuth();updateAuthUI();await loadAccount();showToast('Your account is ready.');}catch(err){showToast(err.message);}});
$('#logoutBtn').addEventListener('click',async()=>{try{await api('/logout',{method:'POST'});}catch(e){}authToken=null;sessionStorage.removeItem('travelMateToken');currentUser=null;updateAuthUI();showToast('You have logged out.');});
$('#tripForm').addEventListener('submit',async e=>{e.preventDefault();if(!currentUser){openAuth('login');showToast('Please log in to save your trip.');return;}const start=$('#startDate').value,end=$('#endDate').value;if(end<start){showToast('End date must be after the start date.');return;}try{await api('/trips',{method:'POST',body:formBody(e.currentTarget)});e.currentTarget.reset();showToast('Your trip has been saved.');await loadAccount();document.querySelector('#accountArea').scrollIntoView({behavior:'smooth'});}catch(err){showToast(err.message);}});
$('#bookingForm').addEventListener('submit',async e=>{e.preventDefault();try{await api('/bookings',{method:'POST',body:formBody(e.currentTarget)});e.currentTarget.reset();showToast('Booking record added.');loadAccount();}catch(err){showToast(err.message);}});
$('#itineraryForm').addEventListener('submit',async e=>{e.preventDefault();try{await api('/itinerary',{method:'POST',body:formBody(e.currentTarget)});e.currentTarget.reset();showToast('Activity added to itinerary.');loadAccount();}catch(err){showToast(err.message);}});
$('#profileForm').addEventListener('submit',async e=>{e.preventDefault();try{const result=await api('/profile',{method:'POST',body:formBody(e.currentTarget)});currentUser=result.user;updateAuthUI();showToast('Profile updated.');}catch(err){showToast(err.message);}});
$$('.tab').forEach(t=>t.addEventListener('click',()=>{$$('.tab').forEach(x=>x.classList.toggle('active',x===t));$$('.tab-panel').forEach(p=>p.classList.add('hidden'));$('#panel-'+t.dataset.tab).classList.remove('hidden');}));
$('#refreshAccount').addEventListener('click',loadAccount);$('#menuToggle').addEventListener('click',()=>$('#mainNav').classList.toggle('open'));$$('#mainNav a').forEach(a=>a.addEventListener('click',()=>$('#mainNav').classList.remove('open')));
const today=new Date().toISOString().slice(0,10);$('#startDate').min=today;$('#endDate').min=today;$('#startDate').addEventListener('change',()=>$('#endDate').min=$('#startDate').value);
renderDestinations();renderPackages();updateAuthUI();
async function restoreSession(){if(!authToken)return;try{const result=await api('/profile');currentUser=result.user;updateAuthUI();await loadAccount();}catch(e){authToken=null;sessionStorage.removeItem('travelMateToken');currentUser=null;updateAuthUI();}}
restoreSession();
