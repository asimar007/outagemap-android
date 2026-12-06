package com.outagemap.app

/**
 * Each service's logo, converted from web/components/icons to vector drawables
 * (res/drawable/logo_*.xml) by scripts/logos/convert.sh. Keyed by the service name in assets/services.json.
 */
object Logos {
    private val BY_NAME: Map<String, Int> = mapOf(
        "Claude" to R.drawable.logo_claude,
        "OpenAI" to R.drawable.logo_openai,
        "DeepSeek" to R.drawable.logo_deepseek,
        "Kimi" to R.drawable.logo_kimi,
        "Groq" to R.drawable.logo_groq,
        "Perplexity" to R.drawable.logo_perplexity,
        "Hugging Face" to R.drawable.logo_hugging_face,
        "AWS" to R.drawable.logo_aws,
        "Google Cloud" to R.drawable.logo_google_cloud,
        "Microsoft Azure" to R.drawable.logo_microsoft_azure,
        "DigitalOcean" to R.drawable.logo_digitalocean,
        "Vercel" to R.drawable.logo_vercel,
        "Netlify" to R.drawable.logo_netlify,
        "Render" to R.drawable.logo_render,
        "Railway" to R.drawable.logo_railway,
        "GitHub" to R.drawable.logo_github,
        "GitLab" to R.drawable.logo_gitlab,
        "Bitbucket" to R.drawable.logo_bitbucket,
        "NPM" to R.drawable.logo_npm,
        "Figma" to R.drawable.logo_figma,
        "Jira" to R.drawable.logo_jira,
        "Notion" to R.drawable.logo_notion,
        "Heroku" to R.drawable.logo_heroku,
        "Docker" to R.drawable.logo_docker,
        "Linear" to R.drawable.logo_linear,
        "Clerk" to R.drawable.logo_clerk,
        "Postman" to R.drawable.logo_postman,
        "HashiCorp" to R.drawable.logo_hashicorp,
        "Cloudflare" to R.drawable.logo_cloudflare,
        "Cloudinary" to R.drawable.logo_cloudinary,
        "ImageKit" to R.drawable.logo_imagekit,
        "Slack" to R.drawable.logo_slack,
        "Discord" to R.drawable.logo_discord,
        "Zoom" to R.drawable.logo_zoom,
        "Loom" to R.drawable.logo_loom,
        "Twilio" to R.drawable.logo_twilio,
        "Reddit" to R.drawable.logo_reddit,
        "HubSpot" to R.drawable.logo_hubspot,
        "CircleCI" to R.drawable.logo_circleci,
        "MongoDB" to R.drawable.logo_mongodb,
        "Supabase" to R.drawable.logo_supabase,
        "Firebase" to R.drawable.logo_firebase,
        "PlanetScale" to R.drawable.logo_planetscale,
        "Upstash" to R.drawable.logo_upstash,
        "Pinecone" to R.drawable.logo_pinecone,
        "SendGrid" to R.drawable.logo_sendgrid,
        "Mailgun" to R.drawable.logo_mailgun,
        "Resend" to R.drawable.logo_resend,
        "Datadog" to R.drawable.logo_datadog,
        "Sentry" to R.drawable.logo_sentry,
        "Grafana" to R.drawable.logo_grafana,
        "Udemy" to R.drawable.logo_udemy,
        "Stripe" to R.drawable.logo_stripe
    )

    /** Logos whose dark fills disappear on the dark theme's background (INVERT_IN_DARK in primitives.tsx). */
    val INVERT_IN_DARK = setOf("Notion", "Sentry")

    fun of(name: String): Int = BY_NAME[name] ?: 0
}
