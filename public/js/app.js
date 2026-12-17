const API = '/api';

let destinations = [];
let packages = [];
let activePackageFilter = 'All';
let currentUser = null;
let authToken = sessionStorage.getItem('travelMateToken') || null;
let pendingAction = null;

const FROM_CITIES = [
  'Hyderabad', 'Bengaluru', 'Mumbai', 'Delhi', 'Chennai',
  'Kolkata', 'Pune', 'Jaipur', 'Kochi', 'Ahmedabad',
  'Goa', 'Manali', 'Varanasi', 'Ooty', 'Agra', 'Darjeeling'
];

const DESTINATION_BOOKING_PRESETS = {
  Goa: {
    airport: 'Goa Dabolim / Mopa (GOI / GOX)',
    station: 'Madgaon Junction (MAO)',
    hotels: [
      { name: 'Baga Sunset Beach Cottages', rate: 2600 },
      { name: 'Candolim Palm Courtyard Resort', rate: 4800 },
      { name: 'Palolem Oceanfront Pool Villa', rate: 8900 }
    ],
    busRate: 1150,
    flightRate: 4600,
    trainRate: 980
  },
  Manali: {
    airport: 'Bhuntar / Chandigarh (KUU / IXC)',
    station: 'Chandigarh / Joginder Nagar (CDG)',
    hotels: [
      { name: 'Old Manali Cedar Homestay', rate: 2200 },
      { name: 'Solang Alpine Pine Cottage', rate: 4400 },
      { name: 'Himalayan Mist Luxury Chalet', rate: 8400 }
    ],
    busRate: 1350,
    flightRate: 5400,
    trainRate: 1100
  },
  Jaipur: {
    airport: 'Jaipur International (JAI)',
    station: 'Jaipur Junction (JP)',
    hotels: [
      { name: 'Pink City Courtyard Inn', rate: 2100 },
      { name: 'Amber Heritage Boutique Haveli', rate: 4600 },
      { name: 'Rajputana Royal Palace Suites', rate: 9200 }
    ],
    busRate: 900,
    flightRate: 4200,
    trainRate: 850
  },
  Kerala: {
    airport: 'Cochin International (COK)',
    station: 'Ernakulam Junction (ERS)',
    hotels: [
      { name: 'Fort Kochi Spice Heritage Home', rate: 2500 },
      { name: 'Munnar Emerald Tea Resort', rate: 5100 },
      { name: 'Alleppey Premium Houseboat Suite', rate: 9500 }
    ],
    busRate: 1200,
    flightRate: 4900,
    trainRate: 1050
  },
  Varanasi: {
    airport: 'Lal Bahadur Shastri (VNS)',
    station: 'Varanasi Junction (BSB)',
    hotels: [
      { name: 'Dashashwamedh Ghat Guesthouse', rate: 1900 },
      { name: 'Kashi Riverfront Heritage Stay', rate: 4200 },
      { name: 'BrijRama Ganges Haveli', rate: 8800 }
    ],
    busRate: 950,
    flightRate: 4500,
    trainRate: 890
  },
  Ooty: {
    airport: 'Coimbatore International (CJB)',
    station: 'Mettupalayam / Udagamandalam (UAM)',
    hotels: [
      { name: 'Ooty Lake Hilltop Lodge', rate: 2300 },
      { name: 'Nilgiri Mist Valley Resort', rate: 4500 },
      { name: 'Tea Estate Colonial Bungalow', rate: 8200 }
    ],
    busRate: 980,
    flightRate: 4400,
    trainRate: 780
  },
  Agra: {
    airport: 'Agra Pandit Deen Dayal (AGR)',
    station: 'Agra Cantt (AGC)',
    hotels: [
      { name: 'Taj East Gate Comfort Stay', rate: 1850 },
      { name: 'Mughal Courtyard Rooftop Hotel', rate: 4100 },
      { name: 'Oberoi Amarvilas View Suite', rate: 9800 }
    ],
    busRate: 750,
    flightRate: 4100,
    trainRate: 790
  },
  Darjeeling: {
    airport: 'Bagdogra Airport (IXB)',
    station: 'New Jalpaiguri (NJP)',
    hotels: [
      { name: 'Chowrasta Ridge Guesthouse', rate: 2400 },
      { name: 'Kanchenjunga View Heritage Hotel', rate: 4700 },
      { name: 'Happy Valley Tea Estate Villa', rate: 8600 }
    ],
    busRate: 1250,
    flightRate: 5300,
    trainRate: 1120
  }
};

const $ = (selector) => document.querySelector(selector);
const $$ = (selector) => [...document.querySelectorAll(selector)];

function escapeHtml(value = '') {
  return String(value).replace(/[&<>"']/g, (ch) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
  }[ch]));
}

function showToast(message) {
  const toast = $('#toast');
  toast.textContent = message;
  toast.classList.add('show');
  clearTimeout(showToast.timer);
  showToast.timer = setTimeout(() => toast.classList.remove('show'), 3200);
}

function formatINR(num) {
  return '₹' + Number(num || 0).toLocaleString('en-IN');
}

function todayISO() {
  return new Date().toISOString().slice(0, 10);
}

function addDaysISO(days) {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return d.toISOString().slice(0, 10);
}

async function api(path, options = {}) {
  const headers = {
    'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8',
    ...(options.headers || {})
  };
  if (authToken) headers.Authorization = `Bearer ${authToken}`;
  const response = await fetch(API + path, { ...options, headers });
  const data = await response.json().catch(() => ({ message: 'Unexpected server response' }));
  if (!response.ok) throw new Error(data.message || 'Something went wrong');
  return data;
}

function formBody(form) {
  return new URLSearchParams(new FormData(form)).toString();
}

function formBodyFromObject(obj) {
  const params = new URLSearchParams();
  Object.entries(obj).forEach(([k, v]) => {
    if (v !== undefined && v !== null) params.append(k, String(v));
  });
  return params.toString();
}

function requireAuthOrQueue(actionFn, promptMessage) {
  if (currentUser) return true;
  pendingAction = actionFn;
  openAuth('login');
  showToast(promptMessage || 'Please log in to continue.');
  return false;
}

async function initCatalog() {
  try {
    const [destRes, pkgRes, healthRes] = await Promise.all([
      api('/destinations', { headers: {} }),
      api('/packages', { headers: {} }),
      api('/health', { headers: {} }).catch(() => null)
    ]);
    destinations = destRes.items || [];
    packages = pkgRes.items || [];
    if (healthRes && healthRes.database === 'connected') {
      $('#dbStatusBadge').textContent = `SQLite connected · ${destinations.length} destinations & ${packages.length} packages`;
    }
  } catch (err) {
    showToast('Could not load catalog from server: ' + err.message);
  }
  renderDestinations();
  populateTripCitySelectors();
  renderPackageFilters();
  renderPackages();
}

function populateTripCitySelectors() {
  const fromSelect = $('#tripFrom');
  const destSelect = $('#tripDestination');
  const allFromOptions = [...new Set([...FROM_CITIES, ...destinations.map((d) => d.name)])];

  fromSelect.innerHTML = '<option value="">Choose a City</option>' +
    allFromOptions.map((c) => `<option value="${escapeHtml(c)}">${escapeHtml(c)}</option>`).join('');

  const updateDestOptions = () => {
    const selectedFrom = fromSelect.value;
    const currentDest = destSelect.value;
    destSelect.innerHTML = '<option value="">Choose a City</option>' +
      destinations
        .filter((d) => d.name !== selectedFrom)
        .map((d) => `<option value="${escapeHtml(d.name)}">${escapeHtml(d.name)}</option>`)
        .join('');
    if (currentDest && currentDest !== selectedFrom) {
      destSelect.value = currentDest;
    }
  };

  if (!fromSelect.dataset.bound) {
    fromSelect.addEventListener('change', updateDestOptions);
    fromSelect.dataset.bound = '1';
  }
  updateDestOptions();
}

function renderDestinations() {
  const grid = $('#destinationGrid');
  if (!destinations.length) {
    grid.innerHTML = '<div class="empty-state">Loading destinations...</div>';
    return;
  }

  grid.innerHTML = destinations.map((d, i) => {
    const num = String(i + 1).padStart(2, '0');
    const placeCount = (d.famousPlaces || []).length;
    return `
      <article class="destination-card" data-dest-id="${escapeHtml(d.id)}" tabindex="0" role="button" aria-label="Explore ${escapeHtml(d.name)} famous places">
        <div class="destination-photo">
          <img src="${escapeHtml(d.image)}" alt="${escapeHtml(d.name)} landscape" loading="lazy">
          <span class="destination-number">${num}</span>
          <span class="destination-places-pill">${placeCount} famous places</span>
        </div>
        <div class="destination-info">
          <div>
            <h3>${escapeHtml(d.name)}</h3>
            <p>${escapeHtml(d.region)}</p>
          </div>
          <span class="circle-arrow" aria-hidden="true">↗</span>
        </div>
      </article>
    `;
  }).join('');

  $$('.destination-card').forEach((card) => {
    const open = () => openDestinationModal(card.dataset.destId);
    card.addEventListener('click', open);
    card.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        open();
      }
    });
  });
}

function renderPackageFilters() {
  const bar = $('#packageFilters');
  const names = ['All', ...packages.map((p) => p.destination)];
  bar.innerHTML = names.map((name) => `
    <button type="button" class="filter-pill ${activePackageFilter === name ? 'active' : ''}" data-filter-dest="${escapeHtml(name)}">
      ${escapeHtml(name)}
    </button>
  `).join('');

  $$('[data-filter-dest]').forEach((btn) => {
    btn.addEventListener('click', () => {
      activePackageFilter = btn.dataset.filterDest;
      renderPackageFilters();
      renderPackages();
    });
  });
}

function renderPackages() {
  const grid = $('#packageGrid');
  const filtered = activePackageFilter === 'All'
    ? packages
    : packages.filter((p) => p.destination === activePackageFilter);

  if (!filtered.length) {
    grid.innerHTML = '<div class="empty-state">No travel packages found for this filter.</div>';
    return;
  }

  grid.innerHTML = filtered.map((p) => {
    const planCount = (p.plans || []).length;
    return `
      <article class="package-card" data-pkg-id="${escapeHtml(p.id)}" tabindex="0" role="button">
        <div class="package-top">
          <span class="package-tag">${escapeHtml(p.tag)}</span>
          <span class="package-days">${escapeHtml(p.days)}</span>
        </div>
        <div class="package-dest-label">${escapeHtml(p.destination)}</div>
        <h3>${escapeHtml(p.name)}</h3>
        <p>${escapeHtml(p.description)}</p>
        <div class="package-services-note">${planCount} Plans · Room, Bus, Flight &amp; Train Demo Bookings</div>
        <div class="package-bottom">
          <strong>${escapeHtml(p.price)}</strong>
          <button type="button">View plans &amp; book ↗</button>
        </div>
      </article>
    `;
  }).join('');

  $$('.package-card').forEach((card) => {
    const open = () => openPackageModal(card.dataset.pkgId);
    card.addEventListener('click', open);
    card.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        open();
      }
    });
  });
}

function buildDemoBookingSection(destName, options = {}) {
  const preset = DESTINATION_BOOKING_PRESETS[destName] || DESTINATION_BOOKING_PRESETS.Goa;
  const includePackageTab = !!options.includePackageTab;
  const selectedPlan = options.selectedPlan || null;
  const defaultTab = options.defaultTab || (includePackageTab ? 'Package' : 'Room');
  const defaultDate = addDaysISO(5);

  const fromOptions = FROM_CITIES
    .filter((c) => c !== destName)
    .map((c) => `<option value="${escapeHtml(c)}">${escapeHtml(c)}</option>`)
    .join('');

  const hotelOptions = preset.hotels
    .map((h, idx) => `<option value="${idx}">${escapeHtml(h.name)} (${formatINR(h.rate)}/night)</option>`)
    .join('');

  return `
    <div class="demo-booking-box" data-dest="${escapeHtml(destName)}">
      <div class="demo-booking-header">
        <div>
          <h3 class="modal-section-title">Demo Bookings — ${escapeHtml(destName)}</h3>
          <p class="modal-section-sub" style="margin:0;">Book demo Rooms, Buses, Flights, Trains${includePackageTab ? ' or Complete Packages' : ''} directly to SQLite.</p>
        </div>
        <span class="demo-badge">DEMO RESERVATION · SAVED IN DB</span>
      </div>

      <div class="booking-tabs">
        ${includePackageTab ? `<button type="button" class="booking-tab ${defaultTab === 'Package' ? 'active' : ''}" data-booking-tab="Package">🎒 Package Plan</button>` : ''}
        <button type="button" class="booking-tab ${defaultTab === 'Room' ? 'active' : ''}" data-booking-tab="Room">🏨 Room Booking</button>
        <button type="button" class="booking-tab ${defaultTab === 'Bus' ? 'active' : ''}" data-booking-tab="Bus">🚌 Bus Booking</button>
        <button type="button" class="booking-tab ${defaultTab === 'Flight' ? 'active' : ''}" data-booking-tab="Flight">✈️ Flight Booking</button>
        <button type="button" class="booking-tab ${defaultTab === 'Train' ? 'active' : ''}" data-booking-tab="Train">🚆 Train Booking</button>
      </div>

      ${includePackageTab ? `
      <form class="demo-form ${defaultTab === 'Package' ? '' : 'hidden'}" data-booking-form="Package">
        <div class="demo-form-grid">
          <label>Selected Plan
            <input type="text" name="planDisplay" id="pkgSelectedPlanInput" value="${escapeHtml(selectedPlan ? `${selectedPlan.tier}: ${selectedPlan.title} (${selectedPlan.price})` : '')}" readonly>
          </label>
          <label>Travel Start Date
            <input type="date" name="travelDate" min="${todayISO()}" value="${defaultDate}" required>
          </label>
          <label>Travellers
            <input type="number" name="travellers" min="1" max="15" value="2" required>
          </label>
        </div>
        <div class="price-summary-box">
          <div>
            <span>Includes Stay, Transport &amp; Sightseeing</span><br>
            <strong id="pkgDemoTotal">${escapeHtml(selectedPlan ? selectedPlan.price + ' / person' : '')}</strong>
          </div>
          <button type="submit" class="btn btn-dark">Confirm Demo Package Booking ↗</button>
        </div>
      </form>
      ` : ''}

      <!-- ROOM BOOKING -->
      <form class="demo-form ${defaultTab === 'Room' ? '' : 'hidden'}" data-booking-form="Room">
        <div class="demo-form-grid">
          <label>Hotel / Stay in ${escapeHtml(destName)}
            <select name="hotelIdx" required>${hotelOptions}</select>
          </label>
          <label>Room Type
            <select name="roomType">
              <option value="1">Standard Room (Base)</option>
              <option value="1.35">Deluxe Balcony (+35%)</option>
              <option value="1.8">Luxury Suite (+80%)</option>
            </select>
          </label>
          <label>Check-in Date
            <input type="date" name="travelDate" min="${todayISO()}" value="${defaultDate}" required>
          </label>
          <label>Nights
            <input type="number" name="nights" min="1" max="14" value="2" required>
          </label>
          <label>Rooms
            <input type="number" name="rooms" min="1" max="5" value="1" required>
          </label>
          <label>Guests
            <input type="number" name="guests" min="1" max="12" value="2" required>
          </label>
        </div>
        <div class="price-summary-box">
          <div>
            <span>Instant Demo Hotel Confirmation</span><br>
            <strong class="live-total" data-total-for="Room"></strong>
          </div>
          <button type="submit" class="btn btn-dark">Confirm Demo Room Booking ↗</button>
        </div>
      </form>

      <!-- BUS BOOKING -->
      <form class="demo-form ${defaultTab === 'Bus' ? '' : 'hidden'}" data-booking-form="Bus">
        <div class="demo-form-grid">
          <label>Departure City
            <select name="fromCity" required>${fromOptions}</select>
          </label>
          <label>Bus Service &amp; Class
            <select name="busClass">
              <option value="1">State Express AC Seater</option>
              <option value="1.35">Volvo Multi-Axle Semi-Sleeper</option>
              <option value="1.6">Luxury AC Sleeper Coach</option>
            </select>
          </label>
          <label>Journey Date
            <input type="date" name="travelDate" min="${todayISO()}" value="${defaultDate}" required>
          </label>
          <label>Destination
            <input type="text" value="${escapeHtml(destName)} Bus Terminal" readonly>
          </label>
          <label>Seats
            <input type="number" name="seats" min="1" max="6" value="2" required>
          </label>
          <label>Boarding Slot
            <select name="slot">
              <option>09:00 PM Overnight</option>
              <option>07:30 AM Morning</option>
              <option>02:00 PM Afternoon</option>
            </select>
          </label>
        </div>
        <div class="price-summary-box">
          <div>
            <span>Demo Seat Reservation with E-Ticket Ref</span><br>
            <strong class="live-total" data-total-for="Bus"></strong>
          </div>
          <button type="submit" class="btn btn-dark">Confirm Demo Bus Booking ↗</button>
        </div>
      </form>

      <!-- FLIGHT BOOKING -->
      <form class="demo-form ${defaultTab === 'Flight' ? '' : 'hidden'}" data-booking-form="Flight">
        <div class="demo-form-grid">
          <label>From City
            <select name="fromCity" required>${fromOptions}</select>
          </label>
          <label>Arrival Airport
            <input type="text" value="${escapeHtml(preset.airport)}" readonly>
          </label>
          <label>Airline
            <select name="airline">
              <option>IndiGo Airlines</option>
              <option>Air India</option>
              <option>Akasa Air</option>
              <option>Air India Express</option>
            </select>
          </label>
          <label>Cabin Class
            <select name="cabin">
              <option value="1">Economy</option>
              <option value="1.45">Premium Economy</option>
              <option value="2.3">Business Class</option>
            </select>
          </label>
          <label>Departure Date
            <input type="date" name="travelDate" min="${todayISO()}" value="${defaultDate}" required>
          </label>
          <label>Passengers
            <input type="number" name="passengers" min="1" max="6" value="2" required>
          </label>
        </div>
        <div class="price-summary-box">
          <div>
            <span>Demo Boarding Pass &amp; PNR Reference</span><br>
            <strong class="live-total" data-total-for="Flight"></strong>
          </div>
          <button type="submit" class="btn btn-dark">Confirm Demo Flight Booking ↗</button>
        </div>
      </form>

      <!-- TRAIN BOOKING -->
      <form class="demo-form ${defaultTab === 'Train' ? '' : 'hidden'}" data-booking-form="Train">
        <div class="demo-form-grid">
          <label>From City
            <select name="fromCity" required>${fromOptions}</select>
          </label>
          <label>Arrival Station
            <input type="text" value="${escapeHtml(preset.station)}" readonly>
          </label>
          <label>Train Service
            <select name="trainName">
              <option>Vande Bharat Express</option>
              <option>Rajdhani / Shatabdi Express</option>
              <option>Superfast Holiday Express</option>
            </select>
          </label>
          <label>Coach Class
            <select name="coach">
              <option value="0.65">Sleeper (SL)</option>
              <option value="1">AC 3 Tier (3A)</option>
              <option value="1.45">AC 2 Tier (2A)</option>
              <option value="1.95">Executive Chair Car (EC)</option>
            </select>
          </label>
          <label>Journey Date
            <input type="date" name="travelDate" min="${todayISO()}" value="${defaultDate}" required>
          </label>
          <label>Passengers
            <input type="number" name="passengers" min="1" max="6" value="2" required>
          </label>
        </div>
        <div class="price-summary-box">
          <div>
            <span>Demo IRCTC-Style PNR Simulation</span><br>
            <strong class="live-total" data-total-for="Train"></strong>
          </div>
          <button type="submit" class="btn btn-dark">Confirm Demo Train Booking ↗</button>
        </div>
      </form>
    </div>
  `;
}

function wireDemoBookingBox(container, destName, getSelectedPlanFn) {
  const preset = DESTINATION_BOOKING_PRESETS[destName] || DESTINATION_BOOKING_PRESETS.Goa;
  const tabs = [...container.querySelectorAll('[data-booking-tab]')];
  const forms = [...container.querySelectorAll('[data-booking-form]')];

  tabs.forEach((tab) => {
    tab.addEventListener('click', () => {
      const target = tab.dataset.bookingTab;
      tabs.forEach((t) => t.classList.toggle('active', t === tab));
      forms.forEach((f) => f.classList.toggle('hidden', f.dataset.bookingForm !== target));
    });
  });

  const updateTotals = () => {
    // Room total
    const roomForm = container.querySelector('[data-booking-form="Room"]');
    if (roomForm) {
      const hotel = preset.hotels[Number(roomForm.hotelIdx.value)] || preset.hotels[0];
      const mult = Number(roomForm.roomType.value || 1);
      const nights = Math.max(1, Number(roomForm.nights.value || 1));
      const rooms = Math.max(1, Number(roomForm.rooms.value || 1));
      const total = Math.round(hotel.rate * mult * nights * rooms);
      roomForm.querySelector('[data-total-for="Room"]').textContent = `${formatINR(total)} (${nights} night${nights > 1 ? 's' : ''}, ${rooms} room${rooms > 1 ? 's' : ''})`;
      roomForm.dataset.computedTotal = formatINR(total);
    }
    // Bus total
    const busForm = container.querySelector('[data-booking-form="Bus"]');
    if (busForm) {
      const mult = Number(busForm.busClass.value || 1);
      const seats = Math.max(1, Number(busForm.seats.value || 1));
      const total = Math.round(preset.busRate * mult * seats);
      busForm.querySelector('[data-total-for="Bus"]').textContent = `${formatINR(total)} (${seats} seat${seats > 1 ? 's' : ''})`;
      busForm.dataset.computedTotal = formatINR(total);
    }
    // Flight total
    const flightForm = container.querySelector('[data-booking-form="Flight"]');
    if (flightForm) {
      const mult = Number(flightForm.cabin.value || 1);
      const pax = Math.max(1, Number(flightForm.passengers.value || 1));
      const total = Math.round(preset.flightRate * mult * pax);
      flightForm.querySelector('[data-total-for="Flight"]').textContent = `${formatINR(total)} (${pax} passenger${pax > 1 ? 's' : ''})`;
      flightForm.dataset.computedTotal = formatINR(total);
    }
    // Train total
    const trainForm = container.querySelector('[data-booking-form="Train"]');
    if (trainForm) {
      const mult = Number(trainForm.coach.value || 1);
      const pax = Math.max(1, Number(trainForm.passengers.value || 1));
      const total = Math.round(preset.trainRate * mult * pax);
      trainForm.querySelector('[data-total-for="Train"]').textContent = `${formatINR(total)} (${pax} passenger${pax > 1 ? 's' : ''})`;
      trainForm.dataset.computedTotal = formatINR(total);
    }
  };

  forms.forEach((form) => {
    form.addEventListener('input', updateTotals);
    form.addEventListener('change', updateTotals);
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      updateTotals();
      const category = form.dataset.bookingForm;
      let payload = null;

      if (category === 'Package') {
        const plan = getSelectedPlanFn ? getSelectedPlanFn() : null;
        if (!plan) {
          showToast('Please select a package plan above first.');
          return;
        }
        const travellers = Math.max(1, Number(form.travellers.value || 1));
        const unitPrice = Number(String(plan.price).replace(/[^\d]/g, '')) || 5000;
        payload = {
          category: 'Package',
          service: `${destName} — ${plan.title} (${plan.tier})`,
          destination: destName,
          travelDate: form.travelDate.value,
          details: `${plan.days} · Stay: ${plan.stay} · Transport: ${plan.transport} · ${travellers} traveller(s)`,
          amount: formatINR(unitPrice * travellers),
          status: 'Confirmed (Demo)'
        };
      } else if (category === 'Room') {
        const hotel = preset.hotels[Number(form.hotelIdx.value)] || preset.hotels[0];
        const roomLabel = form.roomType.selectedOptions[0].text.split(' (')[0];
        payload = {
          category: 'Room',
          service: `${hotel.name} — ${roomLabel}`,
          destination: destName,
          travelDate: form.travelDate.value,
          details: `${form.nights.value} night(s), ${form.rooms.value} room(s), ${form.guests.value} guest(s)`,
          amount: form.dataset.computedTotal,
          status: 'Confirmed (Demo)'
        };
      } else if (category === 'Bus') {
        const busLabel = form.busClass.selectedOptions[0].text;
        payload = {
          category: 'Bus',
          service: `${busLabel} (${form.fromCity.value} → ${destName})`,
          destination: destName,
          travelDate: form.travelDate.value,
          details: `${form.seats.value} seat(s) · ${form.slot.value}`,
          amount: form.dataset.computedTotal,
          status: 'Confirmed (Demo)'
        };
      } else if (category === 'Flight') {
        const cabinLabel = form.cabin.selectedOptions[0].text;
        payload = {
          category: 'Flight',
          service: `${form.airline.value} (${form.fromCity.value} → ${destName})`,
          destination: destName,
          travelDate: form.travelDate.value,
          details: `${cabinLabel} · ${form.passengers.value} passenger(s) · ${preset.airport}`,
          amount: form.dataset.computedTotal,
          status: 'Confirmed (Demo)'
        };
      } else if (category === 'Train') {
        const coachLabel = form.coach.selectedOptions[0].text;
        payload = {
          category: 'Train',
          service: `${form.trainName.value} (${form.fromCity.value} → ${destName})`,
          destination: destName,
          travelDate: form.travelDate.value,
          details: `${coachLabel} · ${form.passengers.value} passenger(s) · ${preset.station}`,
          amount: form.dataset.computedTotal,
          status: 'Confirmed (Demo)'
        };
      }

      const submitBooking = async () => {
        try {
          const res = await api('/bookings', {
            method: 'POST',
            body: formBodyFromObject(payload)
          });
          showToast(`${category} demo booking confirmed! Ref: ${res.item.reference}`);
          await loadAccount();
          activateAccountTab('bookings');
        } catch (err) {
          showToast(err.message);
        }
      };

      if (requireAuthOrQueue(submitBooking, `Please log in to confirm your ${category} demo booking.`)) {
        await submitBooking();
      }
    });
  });

  updateTotals();
}

function openDestinationModal(destId) {
  const dest = destinations.find((d) => d.id === destId || d.name === destId);
  if (!dest) return;

  const relatedPkg = packages.find((p) => p.destinationId === dest.id || p.destination === dest.name);
  const places = dest.famousPlaces || [];

  $('#destModalBody').innerHTML = `
    <div class="modal-hero-row">
      <img class="modal-hero-img" src="${escapeHtml(dest.image)}" alt="${escapeHtml(dest.name)}">
      <div class="modal-hero-copy">
        <span class="eyebrow">${escapeHtml(dest.region)}</span>
        <h2 id="destModalTitle">${escapeHtml(dest.name)}</h2>
        <p>${escapeHtml(dest.description)}</p>
        <div class="modal-meta-row">
          <span class="meta-chip">Best time: ${escapeHtml(dest.bestTime)}</span>
          <span class="meta-chip">${places.length} Famous Places</span>
          ${relatedPkg ? `<button type="button" class="btn btn-dark btn-sm" id="jumpToDestPkg">View ${escapeHtml(dest.name)} Package Plans ↗</button>` : ''}
          <button type="button" class="btn btn-outline btn-sm" id="jumpToPlannerBtn">Plan Custom Trip →</button>
        </div>
      </div>
    </div>

    <div>
      <h3 class="modal-section-title">Famous &amp; Related Places in ${escapeHtml(dest.name)}</h3>
      <p class="modal-section-sub">Explore popular spots and add them directly to your saved itinerary.</p>
      <div class="places-grid">
        ${places.map((pl) => `
          <article class="place-card">
            <div class="place-card-top">
              <h4>${escapeHtml(pl.name)}</h4>
              <span class="place-badge">${escapeHtml(pl.category)}</span>
            </div>
            <p>${escapeHtml(pl.description)}</p>
            <div class="place-footer">
              <span>🕒 ${escapeHtml(pl.timing)}</span>
              <button type="button" class="place-add-btn" data-add-place="${escapeHtml(pl.name)}">+ Add to Itinerary</button>
            </div>
          </article>
        `).join('')}
      </div>
    </div>

    ${buildDemoBookingSection(dest.name, { includePackageTab: false, defaultTab: 'Room' })}
  `;

  $('#destinationModal').classList.remove('hidden');

  const jumpPkg = $('#jumpToDestPkg');
  if (jumpPkg && relatedPkg) {
    jumpPkg.addEventListener('click', () => {
      closeDestinationModal();
      openPackageModal(relatedPkg.id);
    });
  }

  $('#jumpToPlannerBtn').addEventListener('click', () => {
    closeDestinationModal();
    if ($('#tripFrom').value === dest.name) {
      $('#tripFrom').value = '';
      $('#tripFrom').dispatchEvent(new Event('change'));
    }
    $('#tripDestination').value = dest.name;
    location.hash = '#planner';
  });

  $$('#destModalBody [data-add-place]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const placeName = btn.dataset.addPlace;
      const savePlace = async () => {
        try {
          await api('/itinerary', {
            method: 'POST',
            body: formBodyFromObject({
              day: `${dest.name} Visit`,
              activity: placeName
            })
          });
          showToast(`Added "${placeName}" to your itinerary!`);
          await loadAccount();
        } catch (err) {
          showToast(err.message);
        }
      };
      if (requireAuthOrQueue(savePlace, 'Please log in to add places to your itinerary.')) {
        await savePlace();
      }
    });
  });

  wireDemoBookingBox($('#destModalBody'), dest.name, null);
}

function closeDestinationModal() {
  $('#destinationModal').classList.add('hidden');
}

function openPackageModal(pkgId) {
  const pkg = packages.find((p) => p.id === pkgId || p.destination === pkgId);
  if (!pkg) return;

  const dest = destinations.find((d) => d.id === pkg.destinationId || d.name === pkg.destination);
  const plans = pkg.plans || [];
  let selectedPlan = plans[1] || plans[0] || null;

  $('#pkgModalBody').innerHTML = `
    <div class="modal-hero-row">
      <img class="modal-hero-img" src="${escapeHtml(dest ? dest.image : '')}" alt="${escapeHtml(pkg.destination)}">
      <div class="modal-hero-copy">
        <span class="eyebrow">${escapeHtml(pkg.destination)} · ${escapeHtml(pkg.tag)}</span>
        <h2 id="pkgModalTitle">${escapeHtml(pkg.name)}</h2>
        <p>${escapeHtml(pkg.description)}</p>
        <div class="modal-meta-row">
          <span class="meta-chip">${escapeHtml(pkg.days)}</span>
          <span class="meta-chip">${escapeHtml(pkg.price)}</span>
          <button type="button" class="btn btn-outline btn-sm" id="viewFamousPlacesFromPkg">See ${escapeHtml(pkg.destination)} Famous Places →</button>
        </div>
      </div>
    </div>

    <div>
      <h3 class="modal-section-title">Choose a Travel Plan for ${escapeHtml(pkg.destination)}</h3>
      <p class="modal-section-sub">Compare Budget, Classic &amp; Luxury plans. Click a plan to select it for demo booking or save it to My Trips.</p>
      <div class="plans-grid" id="plansGrid">
        ${plans.map((pl) => `
          <div class="plan-card ${selectedPlan && selectedPlan.id === pl.id ? 'selected' : ''}" data-plan-id="${escapeHtml(pl.id)}">
            <div class="plan-card-head">
              <span class="plan-tier">${escapeHtml(pl.tier)}</span>
              <strong class="plan-price">${escapeHtml(pl.price)}</strong>
            </div>
            <h4>${escapeHtml(pl.title)}</h4>
            <div class="plan-days">${escapeHtml(pl.days)}</div>
            <div class="plan-specs">
              <strong>Stay:</strong> ${escapeHtml(pl.stay)}<br>
              <strong>Transport:</strong> ${escapeHtml(pl.transport)}<br>
              <strong>Highlights:</strong> ${escapeHtml(pl.highlights)}
            </div>
            <div class="plan-itinerary">${escapeHtml(pl.itinerarySummary)}</div>
            <div class="plan-actions">
              <button type="button" class="btn btn-dark btn-sm" data-select-plan="${escapeHtml(pl.id)}">
                ${selectedPlan && selectedPlan.id === pl.id ? 'Selected ✓' : 'Select Plan'}
              </button>
              <button type="button" class="btn btn-outline btn-sm" data-save-plan-trip="${escapeHtml(pl.id)}">Save as Trip</button>
            </div>
          </div>
        `).join('')}
      </div>
    </div>

    ${buildDemoBookingSection(pkg.destination, { includePackageTab: true, selectedPlan, defaultTab: 'Package' })}
  `;

  $('#packageModal').classList.remove('hidden');

  const viewPlacesBtn = $('#viewFamousPlacesFromPkg');
  if (viewPlacesBtn && dest) {
    viewPlacesBtn.addEventListener('click', () => {
      closePackageModal();
      openDestinationModal(dest.id);
    });
  }

  const updatePlanSelectionUI = (planId) => {
    selectedPlan = plans.find((p) => p.id === planId) || selectedPlan;
    $$('#plansGrid .plan-card').forEach((card) => {
      const isSel = card.dataset.planId === selectedPlan.id;
      card.classList.toggle('selected', isSel);
      const selBtn = card.querySelector('[data-select-plan]');
      if (selBtn) selBtn.textContent = isSel ? 'Selected ✓' : 'Select Plan';
    });
    const planInput = $('#pkgSelectedPlanInput');
    const pkgTotal = $('#pkgDemoTotal');
    if (planInput && selectedPlan) {
      planInput.value = `${selectedPlan.tier}: ${selectedPlan.title} (${selectedPlan.price})`;
    }
    if (pkgTotal && selectedPlan) {
      pkgTotal.textContent = `${selectedPlan.price} / person`;
    }
  };

  $$('#plansGrid .plan-card').forEach((card) => {
    card.addEventListener('click', (e) => {
      if (e.target.closest('[data-save-plan-trip]')) return;
      updatePlanSelectionUI(card.dataset.planId);
    });
  });

  $$('#plansGrid [data-save-plan-trip]').forEach((btn) => {
    btn.addEventListener('click', async (e) => {
      e.stopPropagation();
      const plan = plans.find((p) => p.id === btn.dataset.savePlanTrip);
      if (!plan) return;
      const nightsCount = parseInt(plan.days, 10) || 3;
      const savePlanTrip = async () => {
        try {
          await api('/trips', {
            method: 'POST',
            body: formBodyFromObject({
              from: 'Hyderabad',
              destination: pkg.destination,
              startDate: addDaysISO(7),
              endDate: addDaysISO(7 + nightsCount),
              travellers: 2,
              travelStyle: pkg.tag,
              notes: `${plan.tier} Plan: ${plan.title} (${plan.price}) — ${plan.highlights}`
            })
          });
          showToast(`Saved "${plan.title}" to My Trips!`);
          await loadAccount();
          activateAccountTab('my-trips');
        } catch (err) {
          showToast(err.message);
        }
      };
      if (requireAuthOrQueue(savePlanTrip, 'Please log in to save this package plan as a trip.')) {
        await savePlanTrip();
      }
    });
  });

  wireDemoBookingBox($('#pkgModalBody'), pkg.destination, () => selectedPlan);
}

function closePackageModal() {
  $('#packageModal').classList.add('hidden');
}

function openAuth(mode = 'login') {
  $('#authModal').classList.remove('hidden');
  setAuthMode(mode);
}

function closeAuth() {
  $('#authModal').classList.add('hidden');
}

function setAuthMode(mode) {
  $$('.auth-tab').forEach((t) => t.classList.toggle('active', t.dataset.auth === mode));
  $('#loginForm').classList.toggle('hidden', mode !== 'login');
  $('#registerForm').classList.toggle('hidden', mode !== 'register');
}

function updateAuthUI() {
  const logged = !!currentUser;
  $('#loginOpen').classList.toggle('hidden', logged);
  $('#registerOpen').classList.toggle('hidden', logged);
  $('#logoutBtn').classList.toggle('hidden', !logged);
  $('#accountArea').classList.toggle('hidden', !logged);
  if (logged && currentUser.name) {
    $('#welcomeName').textContent = currentUser.name.split(' ')[0];
  }
}

function activateAccountTab(tabName) {
  $$('.tab').forEach((x) => x.classList.toggle('active', x.dataset.tab === tabName));
  $$('.tab-panel').forEach((p) => p.classList.add('hidden'));
  const panel = $('#panel-' + tabName);
  if (panel) panel.classList.remove('hidden');
}

async function loadAccount() {
  if (!currentUser) return;
  try {
    const [profile, trips, bookings, items] = await Promise.all([
      api('/profile'),
      api('/trips'),
      api('/bookings'),
      api('/itinerary')
    ]);
    currentUser = profile.user;
    updateAuthUI();
    $('#profileForm [name="name"]').value = currentUser.name || '';
    $('#profileForm [name="email"]').value = currentUser.email || '';
    $('#profileForm [name="phone"]').value = currentUser.phone || '';
    renderRecords('#myTripsList', trips.items, 'trip');
    renderRecords('#bookingList', bookings.items, 'booking');
    renderRecords('#itineraryList', items.items, 'itinerary');
  } catch (e) {
    showToast(e.message);
  }
}

function renderRecords(selector, items, type) {
  const el = $(selector);
  if (!items || !items.length) {
    el.innerHTML = '<div class="empty-state">Nothing here yet. Explore destinations or packages to add your first item.</div>';
    return;
  }

  el.innerHTML = items.map((item) => {
    let badges = '';
    let title = '';
    let details = '';

    if (type === 'trip') {
      const route = item.fromCity ? `${item.fromCity} → ${item.destination}` : item.destination;
      title = route;
      badges = `<div class="record-badges"><span class="category-pill">${escapeHtml(item.travelStyle || 'Trip')}</span></div>`;
      details = `${item.startDate} to ${item.endDate} · ${item.travellers} traveller(s)${item.notes ? ' · ' + item.notes : ''}`;
    } else if (type === 'booking') {
      title = item.service;
      badges = `
        <div class="record-badges">
          <span class="category-pill">${escapeHtml(item.category || 'General')}</span>
          <span class="status-pill">${escapeHtml(item.status || 'Confirmed (Demo)')}</span>
          ${item.destination ? `<span class="meta-chip">${escapeHtml(item.destination)}</span>` : ''}
        </div>`;
      const parts = [
        item.reference ? `Ref: ${item.reference}` : null,
        item.travelDate ? `Travel: ${item.travelDate}` : null,
        item.details ? item.details : null,
        item.amount ? `Amount: ${item.amount}` : null,
        `Booked: ${item.createdAt}`
      ].filter(Boolean);
      details = parts.join(' · ');
    } else {
      title = item.activity;
      details = `${item.day}`;
    }

    return `
      <div class="record-card">
        <div>
          ${badges}
          <h4>${escapeHtml(title)}</h4>
          <p>${escapeHtml(details)}</p>
        </div>
        <button data-delete="${type}" data-id="${escapeHtml(item.id)}">Remove</button>
      </div>
    `;
  }).join('');

  el.querySelectorAll('[data-delete]').forEach((btn) => {
    btn.addEventListener('click', () => deleteRecord(btn.dataset.delete, btn.dataset.id));
  });
}

async function deleteRecord(type, id) {
  try {
    const endpoint = type === 'itinerary' ? 'itinerary' : `${type}s`;
    await api(`/${endpoint}/${id}`, { method: 'DELETE' });
    showToast('Item removed.');
    loadAccount();
  } catch (e) {
    showToast(e.message);
  }
}

async function handleAuthSuccess(result, toastMsg) {
  authToken = result.token;
  sessionStorage.setItem('travelMateToken', authToken);
  currentUser = result.user;
  closeAuth();
  updateAuthUI();
  await loadAccount();
  showToast(toastMsg);
  if (pendingAction) {
    const fn = pendingAction;
    pendingAction = null;
    await fn();
  }
}

// Event listeners
$('#loginOpen').addEventListener('click', () => openAuth('login'));
$('#registerOpen').addEventListener('click', () => openAuth('register'));
$('#modalClose').addEventListener('click', closeAuth);
$('#destModalClose').addEventListener('click', closeDestinationModal);
$('#pkgModalClose').addEventListener('click', closePackageModal);

$('#authModal').addEventListener('click', (e) => {
  if (e.target.id === 'authModal') closeAuth();
});
$('#destinationModal').addEventListener('click', (e) => {
  if (e.target.id === 'destinationModal') closeDestinationModal();
});
$('#packageModal').addEventListener('click', (e) => {
  if (e.target.id === 'packageModal') closePackageModal();
});

document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    closeAuth();
    closeDestinationModal();
    closePackageModal();
  }
});

$('#navMyTrips').addEventListener('click', (e) => {
  if (!currentUser) {
    e.preventDefault();
    openAuth('login');
    showToast('Please log in to view your saved trips and demo bookings.');
  }
});

$$('.auth-tab').forEach((t) => t.addEventListener('click', () => setAuthMode(t.dataset.auth)));

$('#loginForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  try {
    const result = await api('/login', { method: 'POST', body: formBody(e.currentTarget) });
    await handleAuthSuccess(result, 'You are logged in.');
  } catch (err) {
    showToast(err.message);
  }
});

$('#registerForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  try {
    const result = await api('/register', { method: 'POST', body: formBody(e.currentTarget) });
    e.currentTarget.reset();
    await handleAuthSuccess(result, 'Your account is ready.');
  } catch (err) {
    showToast(err.message);
  }
});

$('#logoutBtn').addEventListener('click', async () => {
  try {
    await api('/logout', { method: 'POST' });
  } catch (e) {}
  authToken = null;
  pendingAction = null;
  sessionStorage.removeItem('travelMateToken');
  currentUser = null;
  updateAuthUI();
  showToast('You have logged out.');
});

$('#tripForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  const formEl = e.currentTarget;
  const start = $('#startDate').value;
  const end = $('#endDate').value;
  if (end < start) {
    showToast('End date must be after the start date.');
    return;
  }

  const submitTrip = async () => {
    try {
      await api('/trips', { method: 'POST', body: formBody(formEl) });
      formEl.reset();
      populateTripCitySelectors();
      showToast('Your trip has been saved to SQLite.');
      await loadAccount();
      activateAccountTab('my-trips');
      $('#accountArea').scrollIntoView({ behavior: 'smooth' });
    } catch (err) {
      showToast(err.message);
    }
  };

  if (requireAuthOrQueue(submitTrip, 'Please log in to save your trip.')) {
    await submitTrip();
  }
});

$('#bookingForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  const formEl = e.currentTarget;
  try {
    const res = await api('/bookings', { method: 'POST', body: formBody(formEl) });
    formEl.reset();
    showToast(`Booking added! Ref: ${res.item.reference}`);
    loadAccount();
  } catch (err) {
    showToast(err.message);
  }
});

$('#itineraryForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  const formEl = e.currentTarget;
  try {
    await api('/itinerary', { method: 'POST', body: formBody(formEl) });
    formEl.reset();
    showToast('Activity added to itinerary.');
    loadAccount();
  } catch (err) {
    showToast(err.message);
  }
});

$('#profileForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  try {
    const result = await api('/profile', { method: 'POST', body: formBody(e.currentTarget) });
    currentUser = result.user;
    updateAuthUI();
    showToast('Profile updated.');
  } catch (err) {
    showToast(err.message);
  }
});

$$('.tab').forEach((t) => t.addEventListener('click', () => activateAccountTab(t.dataset.tab)));
$('#refreshAccount').addEventListener('click', loadAccount);
$('#menuToggle').addEventListener('click', () => $('#mainNav').classList.toggle('open'));
$$('#mainNav a').forEach((a) => a.addEventListener('click', () => $('#mainNav').classList.remove('open')));

const today = todayISO();
$('#startDate').min = today;
$('#endDate').min = today;
$('#startDate').addEventListener('change', () => {
  $('#endDate').min = $('#startDate').value;
});

async function restoreSession() {
  if (!authToken) return;
  try {
    const result = await api('/profile');
    currentUser = result.user;
    updateAuthUI();
    await loadAccount();
  } catch (e) {
    authToken = null;
    sessionStorage.removeItem('travelMateToken');
    currentUser = null;
    updateAuthUI();
  }
}

updateAuthUI();
initCatalog();
restoreSession();
