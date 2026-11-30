package com.karrar.neonaether

import android.graphics.PointF

data class Star(
    var x: Float,
    var y: Float,
    var speed: Float,
    var size: Float,
    var alpha: Int,
    var color: Int
)

data class NebulaOrb(
    var x: Float,
    var y: Float,
    var radius: Float,
    var speedY: Float,
    var color: Int
)

data class Bullet(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radius: Float,
    var damage: Float,
    var color: Int,
    var isPlayer: Boolean,
    var trail: ArrayDeque<PointF> = ArrayDeque()
)

enum class EnemyType {
    SCOUT,      // Fast diamond
    INTERCEPTOR,// Zig-zag dual-wing
    TANK,       // Heavy armored hexagon
    SNIPER,     // Shoots aimed plasma orbs
    BOSS        // Giant multi-phase dreadnought
}

data class Enemy(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radius: Float,
    var hp: Float,
    var maxHp: Float,
    var type: EnemyType,
    var color: Int,
    var shootTimer: Float = 0f,
    var phaseTimer: Float = 0f,
    var hitFlash: Float = 0f,
    var scoreValue: Int = 100
)

enum class PowerUpType {
    WEAPON_UP,  // Increases blaster spread/level
    SHIELD,     // Restores energy shield & HP
    OVERDRIVE   // Rapid fire + laser fury
}

data class PowerUp(
    var x: Float,
    var y: Float,
    var vy: Float,
    var radius: Float,
    var type: PowerUpType,
    var angle: Float = 0f
)

data class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var size: Float,
    var alpha: Float,
    var decay: Float,
    var color: Int,
    var isSpark: Boolean = true
)

data class Shockwave(
    var x: Float,
    var y: Float,
    var radius: Float,
    var maxRadius: Float,
    var alpha: Float,
    var color: Int,
    var strokeWidth: Float = 8f
)

data class FloatingText(
    var x: Float,
    var y: Float,
    var vy: Float,
    var text: String,
    var color: Int,
    var alpha: Float = 1f,
    var scale: Float = 1f
)
