package com.karrar.neonaether

import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class NeonAetherView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private var gameThread: Thread? = null
    @Volatile
    private var isRunning = false

    private val prefs = context.getSharedPreferences("neon_aether_prefs", Context.MODE_PRIVATE)
    private val sound = SoundEngine()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    // Screen dimensions
    private var screenW = 1080f
    private var screenH = 2200f

    // Game states
    enum class GameState { MENU, PLAYING, GAME_OVER }
    private var state = GameState.MENU

    // Player stats
    private var playerX = 540f
    private var playerY = 1750f
    private var targetX = 540f
    private var targetY = 1750f
    private var playerRadius = 38f
    private var playerHp = 100f
    private var playerMaxHp = 100f
    private var shieldEnergy = 100f
    private var weaponLevel = 1
    private var overdriveTimer = 0f
    private var invulnTimer = 0f
    private var fireCooldown = 0f
    private var novaCharge = 100f // 0..100, double tap to unleash Nova Shockwave!

    // Progression
    private var score = 0
    private var highScore = prefs.getInt("high_score", 0)
    private var wave = 1
    private var combo = 0
    private var comboTimer = 0f
    private var spawnTimer = 0f
    private var bossActive = false
    private var nextBossScore = 2500

    // Camera shake & hitstop
    private var shakeIntensity = 0f
    private var globalTime = 0f

    // Touch handling
    private var isTouching = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastTapTime = 0L

    // UI Hitboxes
    private val startBtnRect = RectF()
    private val soundBtnRect = RectF()
    private val novaBtnRect = RectF()

    // World collections
    private val stars = mutableListOf<Star>()
    private val nebulae = mutableListOf<NebulaOrb>()
    private val bullets = mutableListOf<Bullet>()
    private val enemies = mutableListOf<Enemy>()
    private val powerUps = mutableListOf<PowerUp>()
    private val particles = mutableListOf<Particle>()
    private val shockwaves = mutableListOf<Shockwave>()
    private val floatingTexts = mutableListOf<FloatingText>()

    // Reusable Paints (Zero allocation inside render loop for silky 60/120 FPS)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(24f, BlurMaskFilter.Blur.NORMAL)
    }
    private val softGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(55f, BlurMaskFilter.Blur.NORMAL)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val path = Path()

    // Neon Color Palette
    private val colBgTop = Color.parseColor("#040612")
    private val colBgBottom = Color.parseColor("#0D1333")
    private val colCyan = Color.parseColor("#00F5D4")
    private val colMagenta = Color.parseColor("#FF2A85")
    private val colGold = Color.parseColor("#FFD166")
    private val colViolet = Color.parseColor("#9B5DE5")
    private val colBlue = Color.parseColor("#00BBF9")
    private val colCrimson = Color.parseColor("#FF3355")

    init {
        holder.addCallback(this)
        setLayerType(LAYER_TYPE_SOFTWARE, null) // Enables rich BlurMaskFilter neon glow
        isFocusable = true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenW = width.toFloat().coerceAtLeast(720f)
        screenH = height.toFloat().coerceAtLeast(1280f)
        initSpaceEnvironment()
        resetPlayerPosition()

        isRunning = true
        gameThread = Thread(this).apply { start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        screenW = width.toFloat()
        screenH = height.toFloat()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isRunning = false
        try {
            gameThread?.join()
        } catch (_: InterruptedException) {
        }
    }

    private fun initSpaceEnvironment() {
        stars.clear()
        nebulae.clear()

        val starColors = intArrayOf(
            Color.WHITE,
            Color.parseColor("#A8F9FF"),
            Color.parseColor("#FFD6EC"),
            Color.parseColor("#FFE8A3")
        )
        repeat(95) {
            val layer = Random.nextInt(1, 4)
            stars.add(
                Star(
                    x = Random.nextFloat() * screenW,
                    y = Random.nextFloat() * screenH,
                    speed = layer * 110f + Random.nextFloat() * 60f,
                    size = layer * 1.4f + 0.8f,
                    alpha = 90 + layer * 55,
                    color = starColors.random()
                )
            )
        }

        val nebulaColors = intArrayOf(
            Color.argb(38, 0, 245, 212),
            Color.argb(34, 255, 42, 133),
            Color.argb(42, 114, 9, 183)
        )
        repeat(5) {
            nebulae.add(
                NebulaOrb(
                    x = Random.nextFloat() * screenW,
                    y = Random.nextFloat() * screenH,
                    radius = screenW * (0.28f + Random.nextFloat() * 0.22f),
                    speedY = 25f + Random.nextFloat() * 35f,
                    color = nebulaColors[it % nebulaColors.size]
                )
            )
        }
    }

    private fun resetPlayerPosition() {
        playerX = screenW * 0.5f
        playerY = screenH * 0.78f
        targetX = playerX
        targetY = playerY
    }

    private fun startNewGame() {
        bullets.clear()
        enemies.clear()
        powerUps.clear()
        particles.clear()
        shockwaves.clear()
        floatingTexts.clear()

        resetPlayerPosition()
        playerHp = 100f
        shieldEnergy = 100f
        weaponLevel = 1
        overdriveTimer = 0f
        invulnTimer = 1.5f
        novaCharge = 100f
        score = 0
        wave = 1
        combo = 0
        comboTimer = 0f
        spawnTimer = 0.6f
        bossActive = false
        nextBossScore = 2500
        shakeIntensity = 0f

        state = GameState.PLAYING
        sound.playPowerUp()
        spawnShockwave(playerX, playerY, 260f, colCyan, 10f)
    }

    override fun run() {
        var lastTime = System.nanoTime()
        while (isRunning) {
            val now = System.nanoTime()
            val dt = ((now - lastTime) / 1_000_000_000.0f).coerceIn(0.001f, 0.05f)
            lastTime = now

            update(dt)
            renderFrame()
        }
    }

    private fun update(dt: Float) {
        globalTime += dt

        // Update background parallax space
        for (nebula in nebulae) {
            nebula.y += nebula.speedY * dt
            if (nebula.y - nebula.radius > screenH) {
                nebula.y = -nebula.radius
                nebula.x = Random.nextFloat() * screenW
            }
        }
        val speedBoost = if (state == GameState.PLAYING && overdriveTimer > 0f) 2.2f else 1.0f
        for (star in stars) {
            star.y += star.speed * speedBoost * dt
            if (star.y > screenH) {
                star.y = -5f
                star.x = Random.nextFloat() * screenW
            }
        }

        // Decay screen shake
        if (shakeIntensity > 0f) {
            shakeIntensity = (shakeIntensity - dt * 45f).coerceAtLeast(0f)
        }

        updateEffects(dt)

        if (state != GameState.PLAYING) {
            // Idle hover animation in menu
            playerX = screenW * 0.5f + sin(globalTime * 2.2f) * (screenW * 0.16f)
            playerY = screenH * 0.64f + cos(globalTime * 3.1f) * 24f
            if (Random.nextFloat() < 0.6f) {
                emitThrusterParticle(playerX, playerY + 34f, colCyan)
            }
            return
        }

        // Smooth responsive player movement
        val lerpFactor = (18f * dt).coerceAtMost(1f)
        playerX += (targetX - playerX) * lerpFactor
        playerY += (targetY - playerY) * lerpFactor
        playerX = playerX.coerceIn(playerRadius + 16f, screenW - playerRadius - 16f)
        playerY = playerY.coerceIn(screenH * 0.15f, screenH - playerRadius - 40f)

        // Timers
        if (invulnTimer > 0f) invulnTimer -= dt
        if (overdriveTimer > 0f) overdriveTimer -= dt
        if (comboTimer > 0f) {
            comboTimer -= dt
            if (comboTimer <= 0f) combo = 0
        }
        novaCharge = (novaCharge + dt * 5.5f).coerceAtMost(100f)

        // Thruster particles
        emitThrusterParticle(playerX - 12f, playerY + 32f, if (overdriveTimer > 0f) colGold else colCyan)
        emitThrusterParticle(playerX + 12f, playerY + 32f, if (overdriveTimer > 0f) colGold else colCyan)

        // Auto-Fire Weapons
        fireCooldown -= dt
        val fireRate = when {
            overdriveTimer > 0f -> 0.085f
            weaponLevel >= 3 -> 0.13f
            else -> 0.16f
        }
        if (fireCooldown <= 0f) {
            firePlayerWeapons()
            fireCooldown = fireRate
        }

        // Wave & Enemy Spawning
        wave = 1 + (score / 1200)
        if (!bossActive && score >= nextBossScore) {
            spawnBoss()
        } else if (!bossActive) {
            spawnTimer -= dt
            if (spawnTimer <= 0f) {
                spawnWaveEnemy()
                spawnTimer = (1.15f - wave * 0.06f).coerceIn(0.32f, 1.15f)
            }
        }

        updateBullets(dt)
        updateEnemies(dt)
        updatePowerUps(dt)
    }

    private fun firePlayerWeapons() {
        sound.playLaser(weaponLevel)
        val bColor = if (overdriveTimer > 0f) colGold else colCyan
        val dmg = if (overdriveTimer > 0f) 24f else 16f

        when (weaponLevel) {
            1 -> {
                bullets.add(Bullet(playerX, playerY - 36f, 0f, -1550f, 9f, dmg, bColor, true))
            }
            2 -> {
                bullets.add(Bullet(playerX - 18f, playerY - 30f, 0f, -1600f, 9f, dmg, bColor, true))
                bullets.add(Bullet(playerX + 18f, playerY - 30f, 0f, -1600f, 9f, dmg, bColor, true))
            }
            3 -> {
                bullets.add(Bullet(playerX, playerY - 38f, 0f, -1650f, 10f, dmg, bColor, true))
                bullets.add(Bullet(playerX - 22f, playerY - 26f, -140f, -1600f, 8.5f, dmg * 0.85f, colBlue, true))
                bullets.add(Bullet(playerX + 22f, playerY - 26f, 140f, -1600f, 8.5f, dmg * 0.85f, colBlue, true))
            }
            else -> {
                bullets.add(Bullet(playerX - 14f, playerY - 38f, 0f, -1720f, 10f, dmg, bColor, true))
                bullets.add(Bullet(playerX + 14f, playerY - 38f, 0f, -1720f, 10f, dmg, bColor, true))
                bullets.add(Bullet(playerX - 28f, playerY - 22f, -240f, -1620f, 8.5f, dmg * 0.8f, colMagenta, true))
                bullets.add(Bullet(playerX + 28f, playerY - 22f, 240f, -1620f, 8.5f, dmg * 0.8f, colMagenta, true))
            }
        }
    }

    private fun triggerNovaBlast() {
        if (novaCharge < 100f || state != GameState.PLAYING) return
        novaCharge = 0f
        invulnTimer = 1.2f
        shakeIntensity = 26f
        sound.playExplosion(big = true)
        vibrateDevice(110)

        spawnShockwave(playerX, playerY, screenW * 0.95f, colCyan, 18f)
        spawnShockwave(playerX, playerY, screenW * 0.65f, colMagenta, 12f)
        addFloatingText(playerX, playerY - 80f, "NOVA BLAST!", colCyan, 1.35f)

        // Wipe enemy bullets
        bullets.removeAll { !it.isPlayer }

        // Heavy damage to all enemies on screen
        val iterator = enemies.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            e.hp -= 180f
            e.hitFlash = 0.25f
            emitExplosion(e.x, e.y, e.color, 14)
            if (e.hp <= 0f) {
                onEnemyDestroyed(e)
                iterator.remove()
            }
        }
    }

    private fun spawnWaveEnemy() {
        val margin = 75f
        val x = margin + Random.nextFloat() * (screenW - margin * 2)
        val roll = Random.nextFloat()

        val enemy = when {
            roll < 0.42f -> Enemy(
                x = x, y = -60f,
                vx = (Random.nextFloat() - 0.5f) * 140f,
                vy = 320f + wave * 24f,
                radius = 34f,
                hp = 26f + wave * 5f,
                maxHp = 26f + wave * 5f,
                type = EnemyType.SCOUT,
                color = colMagenta,
                scoreValue = 100
            )
            roll < 0.72f -> Enemy(
                x = x, y = -60f,
                vx = 240f,
                vy = 250f + wave * 18f,
                radius = 38f,
                hp = 42f + wave * 8f,
                maxHp = 42f + wave * 8f,
                type = EnemyType.INTERCEPTOR,
                color = colViolet,
                scoreValue = 160
            )
            roll < 0.90f -> Enemy(
                x = x, y = -70f,
                vx = 0f,
                vy = 180f + wave * 12f,
                radius = 44f,
                hp = 55f + wave * 10f,
                maxHp = 55f + wave * 10f,
                type = EnemyType.SNIPER,
                color = colGold,
                shootTimer = 1.1f,
                scoreValue = 220
            )
            else -> Enemy(
                x = x, y = -80f,
                vx = (Random.nextFloat() - 0.5f) * 70f,
                vy = 135f + wave * 8f,
                radius = 56f,
                hp = 130f + wave * 22f,
                maxHp = 130f + wave * 22f,
                type = EnemyType.TANK,
                color = colCrimson,
                scoreValue = 350
            )
        }
        enemies.add(enemy)
    }

    private fun spawnBoss() {
        bossActive = true
        val bossHp = 1200f + wave * 350f
        enemies.add(
            Enemy(
                x = screenW * 0.5f,
                y = -140f,
                vx = 180f,
                vy = 110f,
                radius = 105f,
                hp = bossHp,
                maxHp = bossHp,
                type = EnemyType.BOSS,
                color = colCrimson,
                shootTimer = 1.2f,
                scoreValue = 2000
            )
        )
        addFloatingText(screenW * 0.5f, screenH * 0.35f, "WARNING: DREADNOUGHT", colCrimson, 1.3f)
        sound.playHit()
    }

    private fun updateBullets(dt: Float) {
        val iter = bullets.iterator()
        while (iter.hasNext()) {
            val b = iter.next()
            b.trail.addFirst(PointF(b.x, b.y))
            if (b.trail.size > 6) b.trail.removeLast()

            b.x += b.vx * dt
            b.y += b.vy * dt

            if (b.y < -80f || b.y > screenH + 80f || b.x < -80f || b.x > screenW + 80f) {
                iter.remove()
                continue
            }

            if (b.isPlayer) {
                var hit = false
                val eIter = enemies.iterator()
                while (eIter.hasNext()) {
                    val e = eIter.next()
                    val dist = hypot(b.x - e.x, b.y - e.y)
                    if (dist < b.radius + e.radius) {
                        e.hp -= b.damage
                        e.hitFlash = 0.08f
                        emitSpark(b.x, b.y, b.color, 5)
                        hit = true

                        if (e.hp <= 0f) {
                            onEnemyDestroyed(e)
                            eIter.remove()
                        }
                        break
                    }
                }
                if (hit) iter.remove()
            } else {
                // Enemy bullet vs Player
                if (invulnTimer <= 0f) {
                    val dist = hypot(b.x - playerX, b.y - playerY)
                    if (dist < b.radius + playerRadius * 0.72f) {
                        damagePlayer(18f)
                        iter.remove()
                    }
                }
            }
        }
    }

    private fun updateEnemies(dt: Float) {
        val iter = enemies.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            e.phaseTimer += dt
            if (e.hitFlash > 0f) e.hitFlash -= dt

            when (e.type) {
                EnemyType.SCOUT -> {
                    e.x += e.vx * dt
                    e.y += e.vy * dt
                    if (e.x < e.radius + 20f || e.x > screenW - e.radius - 20f) e.vx = -e.vx
                }
                EnemyType.INTERCEPTOR -> {
                    e.x += sin(e.phaseTimer * 4.5f) * 280f * dt
                    e.y += e.vy * dt
                    e.x = e.x.coerceIn(e.radius + 20f, screenW - e.radius - 20f)
                }
                EnemyType.SNIPER -> {
                    if (e.y < screenH * 0.28f) {
                        e.y += e.vy * dt
                    } else {
                        e.x += sin(e.phaseTimer * 2f) * 90f * dt
                        e.y += 45f * dt
                    }
                    e.shootTimer -= dt
                    if (e.shootTimer <= 0f) {
                        e.shootTimer = 1.7f
                        val angle = atan2(playerY - e.y, playerX - e.x)
                        bullets.add(
                            Bullet(
                                e.x, e.y + e.radius * 0.6f,
                                cos(angle) * 560f, sin(angle) * 560f,
                                12f, 15f, colGold, false
                            )
                        )
                    }
                }
                EnemyType.TANK -> {
                    e.x += e.vx * dt
                    e.y += e.vy * dt
                    if (e.x < e.radius + 20f || e.x > screenW - e.radius - 20f) e.vx = -e.vx
                }
                EnemyType.BOSS -> {
                    if (e.y < screenH * 0.22f) {
                        e.y += e.vy * dt
                    } else {
                        e.x += e.vx * dt
                        if (e.x < e.radius + 40f || e.x > screenW - e.radius - 40f) e.vx = -e.vx
                    }
                    e.shootTimer -= dt
                    if (e.shootTimer <= 0f) {
                        e.shootTimer = 1.15f
                        // Radial fan attack
                        for (i in -2..2) {
                            val angle = (PI / 2.0) + i * 0.24 + sin(e.phaseTimer) * 0.15
                            bullets.add(
                                Bullet(
                                    e.x, e.y + e.radius * 0.65f,
                                    (cos(angle) * 500.0).toFloat(),
                                    (sin(angle) * 500.0).toFloat(),
                                    13f, 20f, colCrimson, false
                                )
                            )
                        }
                    }
                }
            }

            // Collision with player ship
            if (invulnTimer <= 0f) {
                val dist = hypot(e.x - playerX, e.y - playerY)
                if (dist < e.radius + playerRadius * 0.75f) {
                    damagePlayer(if (e.type == EnemyType.BOSS) 35f else 25f)
                    if (e.type != EnemyType.BOSS) {
                        emitExplosion(e.x, e.y, e.color, 18)
                        iter.remove()
                        continue
                    }
                }
            }

            if (e.y - e.radius > screenH + 80f) {
                iter.remove()
            }
        }
    }

    private fun onEnemyDestroyed(e: Enemy) {
        combo++
        comboTimer = 2.8f
        val multiplier = 1 + (combo / 5)
        val earned = e.scoreValue * multiplier
        score += earned
        if (score > highScore) {
            highScore = score
            prefs.edit().putInt("high_score", highScore).apply()
        }

        novaCharge = (novaCharge + if (e.type == EnemyType.BOSS) 50f else 8f).coerceAtMost(100f)

        val isBig = e.type == EnemyType.TANK || e.type == EnemyType.BOSS
        sound.playExplosion(big = isBig)
        shakeIntensity = if (e.type == EnemyType.BOSS) 28f else if (isBig) 14f else 6f
        vibrateDevice(if (isBig) 65 else 22)

        emitExplosion(e.x, e.y, e.color, if (e.type == EnemyType.BOSS) 65 else 24)
        spawnShockwave(e.x, e.y, e.radius * 2.6f, e.color, if (isBig) 10f else 6f)
        addFloatingText(e.x, e.y, "+$earned", if (multiplier > 1) colGold else Color.WHITE, if (isBig) 1.2f else 0.95f)

        if (e.type == EnemyType.BOSS) {
            bossActive = false
            nextBossScore = score + 3500
            spawnPowerUp(e.x - 45f, e.y, PowerUpType.WEAPON_UP)
            spawnPowerUp(e.x + 45f, e.y, PowerUpType.SHIELD)
        } else if (Random.nextFloat() < 0.16f) {
            val types = PowerUpType.values()
            spawnPowerUp(e.x, e.y, types.random())
        }
    }

    private fun spawnPowerUp(x: Float, y: Float, type: PowerUpType) {
        powerUps.add(PowerUp(x, y, 220f, 30f, type))
    }

    private fun updatePowerUps(dt: Float) {
        val iter = powerUps.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.y += p.vy * dt
            p.angle += 150f * dt

            val dist = hypot(p.x - playerX, p.y - playerY)
            if (dist < p.radius + playerRadius + 16f) {
                sound.playPowerUp()
                vibrateDevice(35)
                when (p.type) {
                    PowerUpType.WEAPON_UP -> {
                        weaponLevel = (weaponLevel + 1).coerceAtMost(4)
                        score += 250
                        addFloatingText(playerX, playerY - 65f, "WEAPON LV.$weaponLevel", colCyan, 1.15f)
                        spawnShockwave(playerX, playerY, 170f, colCyan, 7f)
                    }
                    PowerUpType.SHIELD -> {
                        playerHp = (playerHp + 35f).coerceAtMost(playerMaxHp)
                        shieldEnergy = 100f
                        addFloatingText(playerX, playerY - 65f, "SHIELD RESTORED", colBlue, 1.15f)
                        spawnShockwave(playerX, playerY, 170f, colBlue, 7f)
                    }
                    PowerUpType.OVERDRIVE -> {
                        overdriveTimer = 6.5f
                        addFloatingText(playerX, playerY - 65f, "HYPER OVERDRIVE!", colGold, 1.25f)
                        spawnShockwave(playerX, playerY, 210f, colGold, 9f)
                    }
                }
                iter.remove()
                continue
            }

            if (p.y > screenH + 60f) iter.remove()
        }
    }

    private fun damagePlayer(amount: Float) {
        sound.playHit()
        vibrateDevice(90)
        shakeIntensity = 22f
        invulnTimer = 1.25f
        combo = 0

        if (shieldEnergy > 0f) {
            val absorbed = min(shieldEnergy, amount)
            shieldEnergy -= absorbed
            val rem = amount - absorbed
            playerHp -= rem
            spawnShockwave(playerX, playerY, 150f, colBlue, 8f)
        } else {
            playerHp -= amount
        }

        emitExplosion(playerX, playerY, colCrimson, 22)
        if (weaponLevel > 1) weaponLevel--

        if (playerHp <= 0f) {
            playerHp = 0f
            state = GameState.GAME_OVER
            sound.playExplosion(big = true)
            emitExplosion(playerX, playerY, colCyan, 60)
            spawnShockwave(playerX, playerY, 420f, colMagenta, 14f)
        }
    }

    private fun updateEffects(dt: Float) {
        val pIter = particles.iterator()
        while (pIter.hasNext()) {
            val p = pIter.next()
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.alpha -= p.decay * dt
            if (p.alpha <= 0f) pIter.remove()
        }

        val sIter = shockwaves.iterator()
        while (sIter.hasNext()) {
            val s = sIter.next()
            s.radius += (s.maxRadius - s.radius) * (8f * dt)
            s.alpha -= 2.2f * dt
            if (s.alpha <= 0f) sIter.remove()
        }

        val tIter = floatingTexts.iterator()
        while (tIter.hasNext()) {
            val t = tIter.next()
            t.y += t.vy * dt
            t.alpha -= 0.95f * dt
            if (t.alpha <= 0f) tIter.remove()
        }
    }

    private fun emitThrusterParticle(x: Float, y: Float, color: Int) {
        particles.add(
            Particle(
                x = x + (Random.nextFloat() - 0.5f) * 10f,
                y = y,
                vx = (Random.nextFloat() - 0.5f) * 45f,
                vy = 240f + Random.nextFloat() * 140f,
                size = 5f + Random.nextFloat() * 4f,
                alpha = 0.9f,
                decay = 3.6f,
                color = color,
                isSpark = false
            )
        )
    }

    private fun emitSpark(x: Float, y: Float, color: Int, count: Int) {
        repeat(count) {
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val speed = 120f + Random.nextFloat() * 280f
            particles.add(
                Particle(
                    x = x, y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    size = 4f + Random.nextFloat() * 3f,
                    alpha = 1f,
                    decay = 3.2f,
                    color = color
                )
            )
        }
    }

    private fun emitExplosion(x: Float, y: Float, color: Int, count: Int) {
        repeat(count) {
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val speed = 90f + Random.nextFloat() * 520f
            val c = if (it % 3 == 0) Color.WHITE else color
            particles.add(
                Particle(
                    x = x, y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    size = 5f + Random.nextFloat() * 7f,
                    alpha = 1f,
                    decay = 1.6f + Random.nextFloat() * 1.2f,
                    color = c
                )
            )
        }
    }

    private fun spawnShockwave(x: Float, y: Float, maxR: Float, color: Int, stroke: Float) {
        shockwaves.add(Shockwave(x, y, 16f, maxR, 1f, color, stroke))
    }

    private fun addFloatingText(x: Float, y: Float, text: String, color: Int, scale: Float = 1f) {
        floatingTexts.add(FloatingText(x, y, -95f, text, color, 1f, scale))
    }

    private fun renderFrame() {
        val canvas = holder.lockCanvas() ?: return
        try {
            canvas.save()
            if (shakeIntensity > 0f) {
                val dx = (Random.nextFloat() - 0.5f) * 2f * shakeIntensity
                val dy = (Random.nextFloat() - 0.5f) * 2f * shakeIntensity
                canvas.translate(dx, dy)
            }

            drawBackground(canvas)
            drawShockwaves(canvas)
            drawPowerUps(canvas)
            drawBullets(canvas)
            drawEnemies(canvas)
            if (state != GameState.GAME_OVER) {
                drawPlayerShip(canvas)
            }
            drawParticles(canvas)
            drawFloatingTexts(canvas)

            when (state) {
                GameState.MENU -> drawMenuOverlay(canvas)
                GameState.PLAYING -> drawHud(canvas)
                GameState.GAME_OVER -> drawGameOverOverlay(canvas)
            }

            canvas.restore()
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    private fun drawBackground(canvas: Canvas) {
        paint.shader = LinearGradient(
            0f, 0f, 0f, screenH,
            colBgTop, colBgBottom, Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, screenW, screenH, paint)
        paint.shader = null

        // Glowing Space Nebulae
        for (nebula in nebulae) {
            softGlowPaint.color = nebula.color
            canvas.drawCircle(nebula.x, nebula.y, nebula.radius, softGlowPaint)
        }

        // Subtle Cyber Grid Horizon
        paint.color = Color.argb(18, 0, 245, 212)
        paint.strokeWidth = 2f
        val gridSpacing = 120f
        val offsetY = (globalTime * 90f) % gridSpacing
        var y = offsetY
        while (y < screenH) {
            canvas.drawLine(0f, y, screenW, y, paint)
            y += gridSpacing
        }

        // Multi-layer Parallax Stars
        for (star in stars) {
            paint.color = star.color
            paint.alpha = star.alpha
            canvas.drawCircle(star.x, star.y, star.size, paint)
        }
        paint.alpha = 255
    }

    private fun drawPlayerShip(canvas: Canvas) {
        if (invulnTimer > 0f && ((globalTime * 20).toInt() % 2 == 0)) return

        canvas.save()
        canvas.translate(playerX, playerY)

        // Bank tilt based on horizontal velocity
        val tilt = ((targetX - playerX) * 0.08f).coerceIn(-22f, 22f)
        canvas.rotate(tilt)

        val primaryCol = if (overdriveTimer > 0f) colGold else colCyan

        // Energy Shield Bubble
        if (shieldEnergy > 10f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f
            paint.color = Color.argb((60 + (shieldEnergy * 1.1f)).toInt().coerceAtMost(190), 0, 187, 249)
            canvas.drawCircle(0f, 0f, playerRadius + 16f, paint)
        }

        // Outer Neon Aura
        glowPaint.color = primaryCol
        glowPaint.style = Paint.Style.FILL
        path.reset()
        path.moveTo(0f, -46f)
        path.lineTo(40f, 34f)
        path.lineTo(0f, 18f)
        path.lineTo(-40f, 34f)
        path.close()
        canvas.drawPath(path, glowPaint)

        // Metallic Hull Base
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#0F172A")
        canvas.drawPath(path, paint)

        // Glowing Wing Trims
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4.5f
        paint.color = primaryCol
        canvas.drawPath(path, paint)

        // Inner Plasma Core & Cockpit
        paint.style = Paint.Style.FILL
        paint.color = colMagenta
        path.reset()
        path.moveTo(0f, -22f)
        path.lineTo(12f, 12f)
        path.lineTo(0f, 4f)
        path.lineTo(-12f, 12f)
        path.close()
        canvas.drawPath(path, paint)

        // Wingtip Laser Pods
        paint.color = Color.WHITE
        canvas.drawCircle(-28f, 14f, 4.5f, paint)
        canvas.drawCircle(28f, 14f, 4.5f, paint)

        canvas.restore()
    }

    private fun drawEnemies(canvas: Canvas) {
        for (e in enemies) {
            canvas.save()
            canvas.translate(e.x, e.y)

            val drawColor = if (e.hitFlash > 0f) Color.WHITE else e.color

            glowPaint.color = drawColor
            glowPaint.style = Paint.Style.FILL
            canvas.drawCircle(0f, 0f, e.radius * 0.85f, glowPaint)

            when (e.type) {
                EnemyType.SCOUT -> {
                    canvas.rotate(sin(e.phaseTimer * 5f) * 12f)
                    path.reset()
                    path.moveTo(0f, e.radius)
                    path.lineTo(e.radius * 0.85f, -e.radius * 0.5f)
                    path.lineTo(0f, -e.radius * 0.2f)
                    path.lineTo(-e.radius * 0.85f, -e.radius * 0.5f)
                    path.close()
                    paint.style = Paint.Style.FILL
                    paint.color = Color.parseColor("#180C2E")
                    canvas.drawPath(path, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 4.5f
                    paint.color = drawColor
                    canvas.drawPath(path, paint)
                }
                EnemyType.INTERCEPTOR -> {
                    path.reset()
                    path.moveTo(0f, e.radius)
                    path.lineTo(e.radius, -e.radius * 0.7f)
                    path.lineTo(e.radius * 0.35f, -e.radius * 0.2f)
                    path.lineTo(0f, -e.radius * 0.85f)
                    path.lineTo(-e.radius * 0.35f, -e.radius * 0.2f)
                    path.lineTo(-e.radius, -e.radius * 0.7f)
                    path.close()
                    paint.style = Paint.Style.FILL
                    paint.color = Color.parseColor("#1B1035")
                    canvas.drawPath(path, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 4.5f
                    paint.color = drawColor
                    canvas.drawPath(path, paint)
                }
                EnemyType.SNIPER -> {
                    canvas.rotate(e.phaseTimer * 70f)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 5f
                    paint.color = drawColor
                    canvas.drawRect(-e.radius * 0.65f, -e.radius * 0.65f, e.radius * 0.65f, e.radius * 0.65f, paint)
                    paint.style = Paint.Style.FILL
                    paint.color = colCrimson
                    canvas.drawCircle(0f, 0f, e.radius * 0.35f, paint)
                }
                EnemyType.TANK -> {
                    drawPolygon(canvas, 6, e.radius, e.phaseTimer * 25f, Color.parseColor("#240B18"), drawColor, 6f)
                    paint.style = Paint.Style.FILL
                    paint.color = drawColor
                    canvas.drawCircle(0f, 0f, e.radius * 0.32f, paint)
                }
                EnemyType.BOSS -> {
                    drawPolygon(canvas, 8, e.radius, e.phaseTimer * 18f, Color.parseColor("#1D0816"), drawColor, 7f)
                    drawPolygon(canvas, 6, e.radius * 0.62f, -e.phaseTimer * 32f, Color.parseColor("#2B0D24"), colGold, 5f)
                    paint.style = Paint.Style.FILL
                    paint.color = if (e.hitFlash > 0f) Color.WHITE else colMagenta
                    canvas.drawCircle(0f, 0f, e.radius * 0.28f, paint)
                }
            }

            canvas.restore()

            // Health bar for Tank & Boss
            if (e.type == EnemyType.TANK || e.type == EnemyType.BOSS) {
                val barW = e.radius * 1.8f
                val barH = if (e.type == EnemyType.BOSS) 14f else 8f
                val bx = e.x - barW * 0.5f
                val by = e.y - e.radius - 22f
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(140, 255, 255, 255)
                canvas.drawRoundRect(bx, by, bx + barW, by + barH, 6f, 6f, paint)
                paint.color = e.color
                val ratio = (e.hp / e.maxHp).coerceIn(0f, 1f)
                canvas.drawRoundRect(bx, by, bx + barW * ratio, by + barH, 6f, 6f, paint)
            }
        }
    }

    private fun drawPolygon(canvas: Canvas, sides: Int, r: Float, rotDeg: Float, fillCol: Int, strokeCol: Int, strokeW: Float) {
        canvas.save()
        canvas.rotate(rotDeg)
        path.reset()
        for (i in 0 until sides) {
            val angle = (2.0 * PI * i / sides).toFloat()
            val px = cos(angle) * r
            val py = sin(angle) * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = fillCol
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeW
        paint.color = strokeCol
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    private fun drawBullets(canvas: Canvas) {
        for (b in bullets) {
            // Luminous Trail
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            var idx = 0
            var prevX = b.x
            var prevY = b.y
            for (pt in b.trail) {
                paint.color = b.color
                paint.alpha = (180 - idx * 28).coerceAtLeast(20)
                paint.strokeWidth = (b.radius * 1.4f - idx * 1.5f).coerceAtLeast(2f)
                canvas.drawLine(prevX, prevY, pt.x, pt.y, paint)
                prevX = pt.x
                prevY = pt.y
                idx++
            }
            paint.alpha = 255

            // Glowing Core
            glowPaint.color = b.color
            glowPaint.style = Paint.Style.FILL
            canvas.drawCircle(b.x, b.y, b.radius * 1.4f, glowPaint)

            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawCircle(b.x, b.y, b.radius * 0.7f, paint)
        }
    }

    private fun drawPowerUps(canvas: Canvas) {
        for (p in powerUps) {
            val col = when (p.type) {
                PowerUpType.WEAPON_UP -> colCyan
                PowerUpType.SHIELD -> colBlue
                PowerUpType.OVERDRIVE -> colGold
            }
            val label = when (p.type) {
                PowerUpType.WEAPON_UP -> "W"
                PowerUpType.SHIELD -> "S"
                PowerUpType.OVERDRIVE -> "X"
            }
            glowPaint.color = col
            glowPaint.style = Paint.Style.FILL
            canvas.drawCircle(p.x, p.y, p.radius * 1.35f, glowPaint)

            drawPolygon(canvas, 4, p.radius, p.angle, Color.parseColor("#0B132B"), col, 5f)

            textPaint.color = Color.WHITE
            textPaint.textSize = 28f
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(label, p.x, p.y + 10f, textPaint)
        }
    }

    private fun drawParticles(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        for (p in particles) {
            paint.color = p.color
            paint.alpha = (p.alpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(p.x, p.y, p.size * p.alpha, paint)
        }
        paint.alpha = 255
    }

    private fun drawShockwaves(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        for (s in shockwaves) {
            paint.color = s.color
            paint.alpha = (s.alpha * 255).toInt().coerceIn(0, 255)
            paint.strokeWidth = s.strokeWidth
            canvas.drawCircle(s.x, s.y, s.radius, paint)
        }
        paint.alpha = 255
    }

    private fun drawFloatingTexts(canvas: Canvas) {
        textPaint.textAlign = Paint.Align.CENTER
        for (t in floatingTexts) {
            textPaint.color = t.color
            textPaint.alpha = (t.alpha * 255).toInt().coerceIn(0, 255)
            textPaint.textSize = 36f * t.scale
            canvas.drawText(t.text, t.x, t.y, textPaint)
        }
        textPaint.alpha = 255
    }

    private fun drawHud(canvas: Canvas) {
        val pad = 42f
        val topY = 78f

        // Score & High Score
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Color.WHITE
        textPaint.textSize = 52f
        canvas.drawText("$score", pad, topY, textPaint)

        textPaint.color = colCyan
        textPaint.textSize = 26f
        canvas.drawText("WAVE $wave   •   BEST $highScore", pad, topY + 38f, textPaint)

        if (combo > 1) {
            textPaint.color = colGold
            textPaint.textSize = 32f
            canvas.drawText("COMBO x$combo", pad, topY + 78f, textPaint)
        }

        // Sound Toggle Button (Top Right)
        soundBtnRect.set(screenW - 135f, 38f, screenW - 38f, 118f)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(120, 15, 23, 42)
        canvas.drawRoundRect(soundBtnRect, 22f, 22f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = colCyan
        canvas.drawRoundRect(soundBtnRect, 22f, 22f, paint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Color.WHITE
        textPaint.textSize = 26f
        canvas.drawText(if (sound.muted) "MUTE" else "SFX", soundBtnRect.centerX(), soundBtnRect.centerY() + 9f, textPaint)

        // Bottom Status Bars (HP, Shield, Nova Blast)
        val barWidth = screenW * 0.42f
        val barX = pad
        val hpY = screenH - 95f

        // Hull HP Bar
        drawGlassBar(canvas, barX, hpY, barWidth, 18f, playerHp / playerMaxHp, colMagenta, "HULL")
        // Shield Bar
        drawGlassBar(canvas, barX, hpY + 34f, barWidth, 14f, shieldEnergy / 100f, colBlue, "SHIELD")

        // Nova Blast Button (Bottom Right)
        val novaR = 56f
        val novaCx = screenW - pad - novaR
        val novaCy = screenH - 82f
        novaBtnRect.set(novaCx - novaR, novaCy - novaR, novaCx + novaR, novaCy + novaR)

        val novaReady = novaCharge >= 100f
        if (novaReady) {
            glowPaint.color = colCyan
            glowPaint.style = Paint.Style.FILL
            canvas.drawCircle(novaCx, novaCy, novaR * 1.15f, glowPaint)
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(180, 10, 18, 40)
        canvas.drawCircle(novaCx, novaCy, novaR, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = if (novaReady) colCyan else Color.DKGRAY
        canvas.drawCircle(novaCx, novaCy, novaR, paint)

        if (!novaReady) {
            paint.color = colCyan
            val sweep = (novaCharge / 100f) * 360f
            canvas.drawArc(novaBtnRect, -90f, sweep, false, paint)
        }

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (novaReady) Color.WHITE else Color.LTGRAY
        textPaint.textSize = 24f
        canvas.drawText("NOVA", novaCx, novaCy + 8f, textPaint)
    }

    private fun drawGlassBar(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, ratio: Float, color: Int, label: String) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 255, 255, 255)
        canvas.drawRoundRect(x, y, x + w, y + h, h * 0.5f, h * 0.5f, paint)

        paint.color = color
        canvas.drawRoundRect(x, y, x + w * ratio.coerceIn(0f, 1f), y + h, h * 0.5f, h * 0.5f, paint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = Color.WHITE
        textPaint.textSize = 20f
        canvas.drawText(label, x + 8f, y - 5f, textPaint)
    }

    private fun drawMenuOverlay(canvas: Canvas) {
        val cx = screenW * 0.5f

        // Glowing Game Title
        glowPaint.color = colCyan
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 86f
        textPaint.color = colCyan
        canvas.drawText("NEON AETHER", cx, screenH * 0.24f, textPaint)

        textPaint.textSize = 34f
        textPaint.color = colMagenta
        canvas.drawText("CYBER SPACE ODYSSEY", cx, screenH * 0.285f, textPaint)

        if (highScore > 0) {
            textPaint.textSize = 30f
            textPaint.color = colGold
            canvas.drawText("HIGH SCORE: $highScore", cx, screenH * 0.34f, textPaint)
        }

        // Play Button
        val btnW = screenW * 0.64f
        val btnH = 115f
        startBtnRect.set(cx - btnW * 0.5f, screenH * 0.78f, cx + btnW * 0.5f, screenH * 0.78f + btnH)

        glowPaint.color = colCyan
        glowPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(startBtnRect, 36f, 36f, glowPaint)

        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#081229")
        canvas.drawRoundRect(startBtnRect, 36f, 36f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = colCyan
        canvas.drawRoundRect(startBtnRect, 36f, 36f, paint)

        textPaint.textSize = 42f
        textPaint.color = Color.WHITE
        canvas.drawText("LAUNCH MISSION", cx, startBtnRect.centerY() + 14f, textPaint)

        // Controls Hint & Attribution
        textPaint.textSize = 26f
        textPaint.color = Color.LTGRAY
        canvas.drawText("اسحب للتحكم • اضغط مرتين لتفجير النوفا", cx, startBtnRect.bottom + 55f, textPaint)

        textPaint.textSize = 24f
        textPaint.color = Color.argb(180, 0, 245, 212)
        canvas.drawText("تطوير: كرار سلام الغراوي", cx, screenH - 42f, textPaint)
    }

    private fun drawGameOverOverlay(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(175, 4, 6, 18)
        canvas.drawRect(0f, 0f, screenW, screenH, paint)

        val cx = screenW * 0.5f
        textPaint.textAlign = Paint.Align.CENTER

        textPaint.textSize = 78f
        textPaint.color = colCrimson
        canvas.drawText("SYSTEM OFFLINE", cx, screenH * 0.32f, textPaint)

        textPaint.textSize = 44f
        textPaint.color = Color.WHITE
        canvas.drawText("SCORE: $score", cx, screenH * 0.42f, textPaint)

        textPaint.textSize = 34f
        textPaint.color = colGold
        canvas.drawText("BEST RECORD: $highScore", cx, screenH * 0.48f, textPaint)

        val btnW = screenW * 0.64f
        val btnH = 115f
        startBtnRect.set(cx - btnW * 0.5f, screenH * 0.60f, cx + btnW * 0.5f, screenH * 0.60f + btnH)

        glowPaint.color = colMagenta
        glowPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(startBtnRect, 36f, 36f, glowPaint)

        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#180A24")
        canvas.drawRoundRect(startBtnRect, 36f, 36f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = colMagenta
        canvas.drawRoundRect(startBtnRect, 36f, 36f, paint)

        textPaint.textSize = 40f
        textPaint.color = Color.WHITE
        canvas.drawText("PLAY AGAIN", cx, startBtnRect.centerY() + 14f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val tx = event.x
        val ty = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (state == GameState.MENU || state == GameState.GAME_OVER) {
                    if (startBtnRect.contains(tx, ty)) {
                        startNewGame()
                        return true
                    }
                } else if (state == GameState.PLAYING) {
                    if (soundBtnRect.contains(tx, ty)) {
                        sound.muted = !sound.muted
                        return true
                    }
                    if (novaBtnRect.contains(tx, ty)) {
                        triggerNovaBlast()
                        return true
                    }

                    // Double tap anywhere triggers Nova Blast
                    val now = System.currentTimeMillis()
                    if (now - lastTapTime < 260L) {
                        triggerNovaBlast()
                    }
                    lastTapTime = now

                    isTouching = true
                    lastTouchX = tx
                    lastTouchY = ty
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (state == GameState.PLAYING && isTouching) {
                    val dx = tx - lastTouchX
                    val dy = ty - lastTouchY
                    targetX += dx * 1.25f
                    targetY += dy * 1.25f
                    lastTouchX = tx
                    lastTouchY = ty
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTouching = false
            }
        }
        return true
    }

    private fun vibrateDevice(ms: Long) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(ms)
            }
        } catch (_: Exception) {
        }
    }

    fun pauseGame() {
        isRunning = false
        try {
            gameThread?.join()
        } catch (_: InterruptedException) {
        }
    }

    fun resumeGame() {
        if (!isRunning && holder.surface.isValid) {
            isRunning = true
            gameThread = Thread(this).apply { start() }
        }
    }
}
