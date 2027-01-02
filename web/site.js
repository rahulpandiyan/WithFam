document.documentElement.classList.add('js')
const menu = document.querySelector('.toggle')
const links = document.querySelector('#nav')
const more = links.querySelector('.nav-more')
const compact = matchMedia('(max-width:900px)')
const siteHeader = menu.closest('header')
const syncHeader = () => document.documentElement.style.setProperty('--header-height', siteHeader.offsetHeight + 'px')
syncHeader()
new ResizeObserver(syncHeader).observe(siteHeader)
menu.hidden = false
function setMenu(open) {
  links.classList.toggle('open', open)
  menu.setAttribute('aria-expanded', String(open))
  menu.setAttribute('aria-label', open ? 'Close menu' : 'Menu')
  // Keep the mobile links in place while the panel fades out.
  more.open = compact.matches
  links.inert = compact.matches && !open
  if (open) links.scrollTop = 0
}
setMenu(false)
menu.onclick = event => {
  setMenu(!links.classList.contains('open'))
  if (links.classList.contains('open') && event.detail === 0) links.querySelector('a').focus({preventScroll:true})
}
compact.addEventListener('change', () => setMenu(false))
document.addEventListener('click', event => {
  if (menu.contains(event.target)) return
  if (!links.contains(event.target) || event.target.closest('a')) setMenu(false)
})
document.addEventListener('focusin', event => {
  if (!links.contains(event.target) && !menu.contains(event.target)) setMenu(false)
})
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && (links.classList.contains('open') || (!compact.matches && more.open))) {
    setMenu(false)
    ;(compact.matches ? menu : more.querySelector('summary')).focus()
  }
})

const showroom = document.querySelector('.showroom')
if (showroom) {
  const tabs = [...showroom.querySelectorAll('.screen-select button')]
  const screens = [...showroom.querySelectorAll('.handset img')]
  const viewer = document.querySelector('.viewer')
  let current = 0
  function showScreen(index) {
    current = (index + tabs.length) % tabs.length
    tabs.forEach((tab, i) => {
      tab.setAttribute('aria-pressed', String(i === current))
      screens[i].hidden = i !== current
    })
    const {quote, copy} = tabs[current].dataset
    showroom.querySelector('h3').textContent = quote
    showroom.querySelector('p').textContent = copy
  }
  tabs.forEach((tab, i) => tab.onclick = () => showScreen(i))
  showroom.querySelector('.next').onclick = () => showScreen(current + 1)
  showroom.querySelector('.prev').onclick = () => showScreen(current - 1)
  showroom.querySelector('.enlarge').onclick = () => {
    const img = viewer.querySelector('img')
    img.src = screens[current].src
    img.alt = screens[current].alt
    viewer.showModal()
    viewer.scrollTop = 0
  }
  let start
  const phone = showroom.querySelector('.handset')
  phone.addEventListener('touchstart', e => { start = e.touches[0] }, {passive:true})
  phone.addEventListener('touchend', e => {
    if (!start) return
    const dx = e.changedTouches[0].clientX - start.clientX
    if (Math.abs(dx) > Math.max(48, Math.abs(e.changedTouches[0].clientY - start.clientY))) showScreen(current + Math.sign(dx))
    start = null
  })
}

const player = document.querySelector('.player')
if (player) {
  const trail = player.querySelector('#trail')
  const length = trail.getTotalLength()
  const line = player.querySelector('#travelled')
  const rider = player.querySelector('.moving')
  const chapters = [...document.querySelectorAll('.chapters button')]
  const next = player.querySelector('.next-event')
  const events = [
    [0, 'Arjun left work', '6:00 pm', 'On Arjun’s phone', 'Home by 6:25 pm?', player.querySelector('.dispatch p').textContent],
    [45, 'Slow near Museum Rd', '6:17 pm', 'On the family map', 'Traffic has slowed the ride.', 'In this example Arjun is stuck in traffic. Papa sees the last shared pin and update time. The map alone can’t tell him why Arjun stopped.'],
    [63, 'Arrival unconfirmed', '6:30 pm', 'Circle reminder', 'Has Arjun reached home?', 'It’s five minutes past the estimate. WithFam hasn’t confirmed arrival, so Papa gets a reminder. He sends “Call me when you’re parked.” A weak signal could also explain the delay.'],
    [66, 'Arjun sent SOS', '6:33 pm', 'Sample SOS · No alert sent', '“Can someone come get me?”', 'Arjun pulls over with a flat tyre and triggers SOS. His circle gets an alert with his shared location. His brother calls to arrange a pickup. SOS doesn’t call emergency services.'],
    [100, 'Arjun arrived home', '6:55 pm', 'Saved place alert', '“Made it home, Anna.”', 'Arjun gets a lift from his brother. Once WithFam confirms he’s inside the saved Home area, Papa gets the arrival alert he turned on.']
  ]
  // Sample copy follows PushPayload.from in FirebasePushRelay.kt.
  const alerts = [
    '💨 Just left Office',
    '',
    '⏰ Not at Home yet — please call',
    '🚨 Needs help near Museum Rd',
    '📍 Now at Home'
  ]
  const banner = player.querySelector('.incoming')
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)')
  function notifyFamily(index, time) {
    player.querySelector('.phonebar time').textContent = time.split(' ')[0]
    player.querySelector('.quiet').hidden = Boolean(alerts[index])
    banner.hidden = !alerts[index]
    banner.querySelector('span').textContent = alerts[index]
    banner.getAnimations().forEach(animation => animation.cancel())
    if (!banner.hidden && !reducedMotion.matches) {
      banner.animate([
        {transform:'translateY(-110%)',opacity:0},
        {transform:'translateY(4px)',opacity:1,offset:.8},
        {transform:'translateY(0)',opacity:1}
      ], {duration:460, delay:0, easing:'ease-out',fill:'backwards'})
    }
  }
  let current = 0
  let progress = 0
  let frame
  function draw(value) {
    progress = value
    const point = trail.getPointAtLength(length * value / 100)
    rider.style.left = point.x / 6 + '%'
    rider.style.top = point.y / 3.7 + '%'
    line.style.strokeDasharray = (length * value / 100) + ' ' + length
  }
  const sound = player.querySelector('.ride-sound')
  const feedback = player.querySelector('.ride-actions small')
  const audio = new Audio()
  player.append(audio)
  audio.volume = .55
  const clips = ['departed', null, 'general_alert', 'alert', 'arrived']
  const audioRoot = new URL('assets/', document.querySelector('script[src$="site.js"]').src)
  const times = [0, 7000, 14000, 21000, 30000]
  const end = 35500
  let elapsed = 0
  let previous
  let playing = false
  let audible = true
  function chime(index) {
    audio.pause()
    feedback.textContent = ''
    if (!audible || !clips[index]) return
    audio.src = new URL('wf_' + clips[index] + '.mp3', audioRoot).href
    audio.play().catch(error => {
      if (error.name !== 'AbortError') feedback.textContent = 'Sound unavailable. The ride will continue.'
    })
  }
  function showScene(index) {
    current = index
    const [target, status, time, audience, title, body] = events[index]
    chapters.forEach((button,i) => button.setAttribute('aria-pressed',String(index === i)))
    player.dataset.scene = index
    notifyFamily(index, time)
    player.classList.toggle('arrived', index === events.length - 1)
    player.querySelector('#ride-state').textContent = status
    player.querySelector('.stamp time').textContent = time
    player.querySelector('.stamp span').textContent = audience
    player.querySelector('h3').textContent = title
    player.querySelector('p').textContent = body
    chime(index)
  }
  function labelButton() {
    next.textContent = playing ? 'Pause ride' : elapsed >= end ? 'Replay ride' : elapsed ? 'Resume ride' : 'Play ride'
  }
  function pause() {
    playing = false
    cancelAnimationFrame(frame)
    audio.pause()
    labelButton()
  }
  function tick(now) {
    if (!playing) return
    elapsed += Math.max(0, Math.min(250, now - previous))
    previous = now
    if (elapsed >= end) return pause()
    if (elapsed >= times[current+1]) showScene(current+1)
    const from = events[current][0]
    if (current === events.length-1 || reducedMotion.matches) draw(from)
    else {
      // Let the story settle before moving, especially during the roadside SOS.
      const hold = [1400, 2400, 4000, 4500][current]
      const t = Math.max(0, (elapsed-times[current]-hold)/(times[current+1]-times[current]-hold))
      draw(from + (events[current+1][0]-from)*t*t*(3-2*t))
    }
    frame = requestAnimationFrame(tick)
  }
  function focusRide() {
    const map = player.querySelector('.canvas')
    const top = Math.min(map.getBoundingClientRect().top, player.querySelector('.receiver').getBoundingClientRect().top)
    const bottom = Math.max(player.querySelector('.receiver').getBoundingClientRect().bottom,
      player.querySelector('.ride-actions').getBoundingClientRect().bottom)
    const space = Math.max(siteHeader.offsetHeight + 6, Math.min(100, (innerHeight - (bottom-top))/2))
    window.scrollBy({top:top-space, behavior:reducedMotion.matches ? 'instant' : 'smooth'})
  }
  function openRide() {
    if (location.hash === '#ride' && innerWidth <= 950) focusRide()
  }
  // Keep the ride fragment aligned with the demo as its introduction wraps.
  const ride = document.querySelector('#ride')
  function alignRideLink() {
    const offset = player.getBoundingClientRect().top - ride.getBoundingClientRect().top
    ride.style.scrollMarginTop = innerWidth <= 950 ? (12 - offset) + 'px' : ''
  }
  new ResizeObserver(alignRideLink).observe(ride)
  alignRideLink()
  window.addEventListener('hashchange',openRide)
  window.addEventListener('load', () => requestAnimationFrame(openRide))
  document.querySelectorAll('a[href="#ride"]').forEach(link => link.addEventListener('click', () => {
    if (location.hash === '#ride') requestAnimationFrame(openRide)
  }))
  next.onclick = () => {
    if (playing) return pause()
    if (elapsed >= end) elapsed = 0
    if (!elapsed) {
      draw(0)
      showScene(0)
    }
    playing = true
    previous = performance.now()
    labelButton()
    frame = requestAnimationFrame(tick)
    focusRide()
  }
  sound.onclick = () => {
    audible = !audible
    sound.textContent = audible ? 'Sound on' : 'Sound off'
    sound.setAttribute('aria-pressed', String(audible))
    if (!audible) audio.pause()
    else if (playing) chime(current)
  }
  chapters.forEach((button,i) => button.onclick = () => {
    pause()
    elapsed = times[i]
    draw(events[i][0])
    showScene(i)
    labelButton()
    focusRide()
  })
  document.addEventListener('visibilitychange', () => { if (document.hidden) pause() })
  draw(0)
  player.dataset.scene = 0
  chapters[0].setAttribute('aria-pressed','true')
}

const catalog = document.querySelector('.catalog')
if (catalog) {
  function revealFeature(hash) {
    const feature = document.getElementById(hash.slice(1))
    if (!feature || !catalog.contains(feature)) return
    catalog.open = true
    feature.scrollIntoView({block:'center'})
  }
  document.querySelectorAll('a[href^="#"]').forEach(link => {
    link.addEventListener('click', () => revealFeature(link.hash))
  })
  window.addEventListener('hashchange', () => revealFeature(location.hash))
  revealFeature(location.hash)
  const greetings = { en:'Reached home?', hi:'घर पहुँच गए?', kn:'ಮನೆ ತಲುಪಿದಿರಾ?', ta:'வீட்டுக்கு வந்தாச்சா?', te:'ఇంటికి చేరారా?' }
  const greeting = document.querySelector('#greeting')
  const choices = document.querySelectorAll('[data-lang]')
  choices.forEach(button => {
    button.setAttribute('aria-pressed',String(button.dataset.lang === greeting.lang))
    button.onclick = () => {
      choices.forEach(other => other.setAttribute('aria-pressed',String(other === button)))
      greeting.lang = button.dataset.lang
      greeting.textContent = greetings[greeting.lang]
    }
  })
}
const sharingDemo = document.querySelector('.share-demo');
if (sharingDemo) {
  const modes = sharingDemo.querySelector('.modes');
  const buttons = modes.querySelectorAll('button');
  const preview = sharingDemo.querySelector('.papa');
  const examples = [
    [preview.querySelector('strong').textContent, preview.querySelector('p').textContent],
    ['Arjun · Around Halasuru', 'Papa sees an approximate area. Where available, Bubble changes the map display. The app may still process precise location.'],
    ['Arjun · Arrived home', 'Papa gets a saved-place update without following the ride. WithFam still uses location to detect arrivals and departures.'],
    ['Arjun · Sharing stopped', 'Papa stops getting new location updates from you. Use Safety reset to revoke outgoing access. Previous alerts can still be visible.']
  ];
  buttons.forEach((button, index) => button.addEventListener('click', () => {
    buttons.forEach(item => item.setAttribute('aria-pressed', String(item === button)));
    preview.dataset.mode = index;
    preview.querySelector('strong').textContent = examples[index][0];
    preview.querySelector('p').textContent = examples[index][1];
  }));
  modes.hidden = false;
}

const launch = document.querySelector('#launch')
document.querySelectorAll('[data-store]').forEach(button => {
  button.addEventListener('click', event => {
    if (button.tagName === 'A' && button.getAttribute('href') !== '#') return
    event.preventDefault()
    const ios = button.dataset.store === 'ios'
    launch.querySelector('h3').textContent = ios ? '“Five minutes, macha.”' : 'Almost ready for Android'
    launch.querySelector('p').textContent = ios
      ? 'You know how long that can mean. WithFam for iPhone is coming soon. We’ll skip the countdown for now.'
      : 'WithFam is in private testing. The Google Play download will be here when we launch.'
    launch.showModal()
  })
})

document.querySelectorAll('.mobile-download, header a[href="#download"]').forEach(button => {
 button.addEventListener('click', event => {
  event.preventDefault()
  const apple = /iPhone|iPad|iPod/.test(navigator.userAgent) ||
    (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
  document.querySelector(apple ? '.stores [data-store="ios"]' : '.stores [data-store="android"]').click()
 })
})
const contents = document.querySelector('.contents')
if (contents) {
  const wide = matchMedia('(min-width:901px)')
  const fitIndex = () => { contents.open = wide.matches }
  fitIndex()
  wide.addEventListener('change', fitIndex)
  const entries = contents.querySelectorAll('a')
  entries.forEach(entry => entry.addEventListener('click', () => {
    if (!wide.matches) contents.open = false
  }))
  function markSection() {
    entries.forEach(entry => {
      if (entry.hash === location.hash) entry.setAttribute('aria-current', 'location')
      else entry.removeAttribute('aria-current')
    })
  }
  window.addEventListener('hashchange', markSection)
  markSection()
}
