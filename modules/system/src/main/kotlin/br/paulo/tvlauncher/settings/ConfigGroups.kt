package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.resources.R

/**
 * As Configurações agrupadas por tarefa (15/12/2026): 3 blocos e 11 grupos, para quem procura um ajuste pelo que
 * quer fazer ("as crianças", "a noite") e não pelo nome técnico.
 *
 * Porquê: Paulo achou a tela de Configurações ruim de navegar (9 abas com nomes de sistema, ~217 ajustes) e pediu
 * "algo melhor classificado/agrupado". Para quê: achar o ajuste pela tarefa, sem decorar onde ele mora.
 * Como: cada linha que existe hoje na TV aponta para um [Grupo] pelo nome do seu título ([POR_TITULO]) e cada chave
 * dos Extras pelo seu nome ([POR_CHAVE_EXTRAS]). Paulo escolheu "B + duas colunas" (15/12/2026): no uso Completo a
 * tela mostra à esquerda a busca e os 11 grupos e à direita as linhas do grupo (GroupsMenu.kt, em :ui), com os
 * cartões da tela inicial num cabeçalho que abre no lugar. Com o que se liga: a busca dos ajustes ([BuscaAjustes]) e o mapa de abas
 * dos Extras ([ExtrasAbas]). ConfigGroupsTest garante que toda linha nova das Configurações e toda chave nova dos
 * Extras ganhe um grupo.
 */
enum class Bloco(val titulo: Int) {
    DIA_A_DIA(R.string.cfgg_bloco_dia),
    CASA(R.string.cfgg_bloco_casa),
    MANUTENCAO(R.string.cfgg_bloco_manut),
}

enum class Grupo(val bloco: Bloco, val titulo: Int, val detalhe: Int) {
    TELA_INICIAL(Bloco.DIA_A_DIA, R.string.cfgg_g1, R.string.cfgg_g1_det),
    ASSISTIR(Bloco.DIA_A_DIA, R.string.cfgg_g2, R.string.cfgg_g2_det),
    CRIANCAS(Bloco.DIA_A_DIA, R.string.cfgg_g3, R.string.cfgg_g3_det),
    VISITAS(Bloco.DIA_A_DIA, R.string.cfgg_g4, R.string.cfgg_g4_det),
    NOITE(Bloco.CASA, R.string.cfgg_g5, R.string.cfgg_g5_det),
    AVISOS(Bloco.CASA, R.string.cfgg_g6, R.string.cfgg_g6_det),
    CASA_CONECTADA(Bloco.CASA, R.string.cfgg_g7, R.string.cfgg_g7_det),
    CELULAR(Bloco.CASA, R.string.cfgg_g8, R.string.cfgg_g8_det),
    SISTEMA(Bloco.MANUTENCAO, R.string.cfgg_g9, R.string.cfgg_g9_det),
    AJUDA(Bloco.MANUTENCAO, R.string.cfgg_g10, R.string.cfgg_g10_det),
    AVANCADO(Bloco.MANUTENCAO, R.string.cfgg_g11, R.string.cfgg_g11_det),
}

object ConfigGroups {
    /** Nome do recurso do título da linha (R.string.X → "X") → grupo. */
    val POR_TITULO: Map<String, Grupo> = mapOf(
        // TELA_INICIAL
        "cl_tema" to Grupo.TELA_INICIAL,
        "cruz_apps_icone" to Grupo.TELA_INICIAL,
        "cruz_arte" to Grupo.TELA_INICIAL,
        "cruz_cores" to Grupo.TELA_INICIAL,
        "cruz_icones" to Grupo.TELA_INICIAL,
        "cruz_paralaxe" to Grupo.TELA_INICIAL,
        "cruz_sons" to Grupo.TELA_INICIAL,
        "elv_ac_titulo" to Grupo.TELA_INICIAL,
        "fm_brilho" to Grupo.TELA_INICIAL,
        "fm_contraste" to Grupo.TELA_INICIAL,
        "fm_titulo" to Grupo.TELA_INICIAL,
        "fp_linha" to Grupo.TELA_INICIAL,
        "ft_abrir" to Grupo.TELA_INICIAL,
        "home_retomar" to Grupo.SISTEMA,   // a mesma linha de "Devolver" (ConfigSystemTab): não pula de grupo ao tocar
        "isl_tocando_telas" to Grupo.TELA_INICIAL,
        "oc_titulo" to Grupo.TELA_INICIAL,
        "pb_titulo" to Grupo.TELA_INICIAL,
        "pi_ilha" to Grupo.TELA_INICIAL,
        "pi_titulo" to Grupo.TELA_INICIAL,
        "plg_titulo" to Grupo.TELA_INICIAL,
        "tt_titulo" to Grupo.TELA_INICIAL,
        "uso_titulo" to Grupo.TELA_INICIAL,
        "vp_titulo" to Grupo.TELA_INICIAL,
        "vq_titulo" to Grupo.TELA_INICIAL,
        // ASSISTIR
        "ad_titulo" to Grupo.ASSISTIR,
        "cf_proximo" to Grupo.ASSISTIR,
        "cf_segundo" to Grupo.ASSISTIR,
        "cf_spoiler" to Grupo.ASSISTIR,
        "cl_apagar" to Grupo.ASSISTIR,
        "cl_atualizar_conta" to Grupo.ASSISTIR,
        "cl_cad_m3u" to Grupo.ASSISTIR,
        "cl_cad_xtream" to Grupo.ASSISTIR,
        "cl_testar" to Grupo.ASSISTIR,
        "cl_trocar_endereco" to Grupo.ASSISTIR,
        "elv_ad_titulo" to Grupo.ASSISTIR,
        "elv_sdh_titulo" to Grupo.ASSISTIR,
        "idioma_titulo" to Grupo.ASSISTIR,
        "legenda_conta_titulo" to Grupo.ASSISTIR,
        "quadros_opcao" to Grupo.ASSISTIR,
        "sv_linha" to Grupo.ASSISTIR,
        // CRIANCAS
        "browser_kids_sites" to Grupo.CRIANCAS,
        "cfg_infantil" to Grupo.CRIANCAS,
        "cfg_infantil_escolher" to Grupo.CRIANCAS,
        "cl_aba_parental" to Grupo.CRIANCAS,
        "cl_definir_pin" to Grupo.CRIANCAS,
        "cl_escolher_bloqueados" to Grupo.CRIANCAS,
        "cl_liberar_todos" to Grupo.CRIANCAS,
        "fam_pin" to Grupo.CRIANCAS,
        "idade_titulo" to Grupo.CRIANCAS,
        // VISITAS
        "cfg_visita" to Grupo.VISITAS,
        "cl_apps_visita" to Grupo.VISITAS,
        "hos_apps" to Grupo.VISITAS,
        "hos_encerrar" to Grupo.VISITAS,
        "hos_hora" to Grupo.VISITAS,
        "hos_regras" to Grupo.VISITAS,
        "hos_saida" to Grupo.VISITAS,
        "hos_titulo" to Grupo.VISITAS,
        "hos_total" to Grupo.VISITAS,
        "l51_wifi_qr_titulo" to Grupo.VISITAS,
        "l51_wifi_titulo" to Grupo.VISITAS,
        // NOITE
        "cl_desligar" to Grupo.NOITE,
        "cl_protetor" to Grupo.NOITE,
        "cl_sono_titulo" to Grupo.NOITE,
        "ds_comecar" to Grupo.NOITE,
        "qrd_fotos" to Grupo.NOITE,
        "rw_voltar2" to Grupo.NOITE,
        "sh_fundo" to Grupo.NOITE,
        "sh_ilha_amanha" to Grupo.NOITE,
        "sh_ilha_clima" to Grupo.NOITE,
        "sh_ilha_contagem" to Grupo.NOITE,
        "sh_modo" to Grupo.NOITE,
        "sh_rodar" to Grupo.NOITE,
        "sh_tocando" to Grupo.NOITE,
        "sh_vidro" to Grupo.NOITE,
        "slk_hora" to Grupo.NOITE,
        "slk_ilha" to Grupo.NOITE,
        "slk_lugar" to Grupo.NOITE,
        "su_acordar" to Grupo.NOITE,
        "su_esperar" to Grupo.NOITE,
        "su_horario" to Grupo.NOITE,
        "su_titulo" to Grupo.NOITE,
        // AVISOS
        "ao_cfg" to Grupo.AVISOS,
        "cl_aviso_chuva" to Grupo.AVISOS,
        "cl_end_clima" to Grupo.AVISOS,
        "rc_titulo" to Grupo.AVISOS,
        "tp_cfg" to Grupo.AVISOS,
        "tvm_mural_titulo" to Grupo.AVISOS,
        // CASA_CONECTADA
        "aut_titulo" to Grupo.CASA_CONECTADA,
        "casa_titulo" to Grupo.CASA_CONECTADA,
        "cfg_dns" to Grupo.CASA_CONECTADA,
        "cfg_velocidade" to Grupo.CASA_CONECTADA,
        "pr_cenas" to Grupo.CASA_CONECTADA,
        "tec_titulo" to Grupo.CASA_CONECTADA,
        "tvc_roteador_titulo" to Grupo.CASA_CONECTADA,
        "tvc_time_titulo" to Grupo.CASA_CONECTADA,
        "tvc_un_aviso" to Grupo.CASA_CONECTADA,
        "tvc_un_cert" to Grupo.CASA_CONECTADA,
        "tvc_un_chave" to Grupo.CASA_CONECTADA,
        "tvc_un_endereco" to Grupo.CASA_CONECTADA,
        "tvc_un_ligado" to Grupo.CASA_CONECTADA,
        // CELULAR
        "cl_acesso_claude" to Grupo.CELULAR,
        "cl_cf_pin" to Grupo.CELULAR,
        "cl_conectar_qr" to Grupo.CELULAR,
        "cl_entrar_celular" to Grupo.CELULAR,
        "cl_logins" to Grupo.CELULAR,
        "cl_painel" to Grupo.CELULAR,
        "cl_rede_tailscale" to Grupo.CELULAR,
        "cl_shell_claude" to Grupo.CELULAR,
        "cuidar_titulo" to Grupo.CELULAR,
        "mtp_pcs" to Grupo.CELULAR,
        "ur_titulo" to Grupo.CELULAR,
        // SISTEMA
        "app_language_title" to Grupo.SISTEMA,
        "bkn_titulo" to Grupo.SISTEMA,
        "vlt_titulo" to Grupo.SISTEMA,
        "lpush_titulo" to Grupo.CELULAR,
        "brand_splash" to Grupo.SISTEMA,
        "cfg_atualizar" to Grupo.SISTEMA,
        "cfg_instalar" to Grupo.SISTEMA,
        "desf_tela" to Grupo.SISTEMA,
        "energy_price" to Grupo.SISTEMA,
        "energy_watts" to Grupo.SISTEMA,
        "l51_uso_titulo" to Grupo.SISTEMA,
        "mtv_fila_titulo" to Grupo.SISTEMA,
        "mtv_titulo" to Grupo.SISTEMA,
        "nsc_titulo" to Grupo.SISTEMA,
        "smem_titulo" to Grupo.SISTEMA,
        "st_titulo" to Grupo.SISTEMA,
        "ver_novidades" to Grupo.SISTEMA,
        // AJUDA
        "cl_demo" to Grupo.AJUDA,
        // AVANCADO
        "cfg_parear" to Grupo.AVANCADO,
        "cfg_perm_fixas" to Grupo.AVANCADO,
        "cfg_vig_liberar" to Grupo.AVANCADO,
        "cl_liberar_tudo" to Grupo.AVANCADO,
        "cl_mostrar_todos" to Grupo.AVANCADO,
        "dd_titulo" to Grupo.AVANCADO,
        "elv_lp_titulo" to Grupo.AVANCADO,
        "emd_titulo" to Grupo.AVANCADO,
        "emp_titulo" to Grupo.AVANCADO,
        "extras_titulo" to Grupo.AVANCADO,
        "fb_desfazer" to Grupo.AVANCADO,
        "fb_titulo" to Grupo.AVANCADO,
        "osh_titulo" to Grupo.AVANCADO,
    )

    /** Chave dos Extras (ExtrasAbas.MAPA) → grupo. */
    val POR_CHAVE_EXTRAS: Map<String, Grupo> = mapOf(
        // TELA_INICIAL
        "CARD_JOGOS" to Grupo.TELA_INICIAL,
        "CARTAO_CONTAGEM" to Grupo.TELA_INICIAL,
        "CARTAO_COTACAO" to Grupo.TELA_INICIAL,
        "CARTAO_LEMBRETE_CASA" to Grupo.TELA_INICIAL,
        "CARTAO_LUA" to Grupo.TELA_INICIAL,
        "CARTAO_PLACAR" to Grupo.TELA_INICIAL,
        "CARTAO_SERVICO" to Grupo.TELA_INICIAL,
        "CONTROLE_ABRE_JOGOS" to Grupo.TELA_INICIAL,
        "COR_DO_FUNDO" to Grupo.TELA_INICIAL,
        "HOJE_NA_TV" to Grupo.TELA_INICIAL,
        "LER_FOCO" to Grupo.TELA_INICIAL,
        "MODO_SIMPLES" to Grupo.TELA_INICIAL,
        "SOM_NAVEGACAO" to Grupo.TELA_INICIAL,
        "TOCANDO_AGORA" to Grupo.TELA_INICIAL,
        // ASSISTIR
        "ENTRADAS_TV" to Grupo.ASSISTIR,
        "MODO_JOGO" to Grupo.ASSISTIR,
        // CRIANCAS
        "HORA_DORMIR" to Grupo.CRIANCAS,
        "PIN_HOME" to Grupo.CRIANCAS,
        "TEMPO_TELA" to Grupo.CRIANCAS,
        // NOITE
        "FILTRO_NOTURNO" to Grupo.NOITE,
        "PRESENCA" to Grupo.NOITE,
        "SONO_SUAVE" to Grupo.NOITE,
        // AVISOS
        "AGENDA_TODAS" to Grupo.AVISOS,
        "AVISO_ALARME" to Grupo.AVISOS,
        "AVISO_CAMPAINHA" to Grupo.AVISOS,
        "AVISO_PESSOA" to Grupo.AVISOS,
        "MURAL" to Grupo.AVISOS,
        "NAO_PERTURBE" to Grupo.AVISOS,
        "NAO_PERTURBE_FILME" to Grupo.AVISOS,
        // CASA_CONECTADA
        "DIARIO_DNS" to Grupo.CASA_CONECTADA,
        // CELULAR
        "RECADO_LINK" to Grupo.CELULAR,
        "VER_TELA" to Grupo.CELULAR,
        // SISTEMA
        "JANELA_OTA" to Grupo.SISTEMA,
        "MODO_LEVE" to Grupo.SISTEMA,
        "RETROSPECTIVA" to Grupo.SISTEMA,
        "RETROSPECTIVA_ANO" to Grupo.SISTEMA,
        // AVANCADO
        "ABERTURA_PRONTA" to Grupo.AVANCADO,
        "DEBLOAT_POS_OTA" to Grupo.AVANCADO,
        "TRAVAR_CRITICOS" to Grupo.AVANCADO,
    )

    /**
     * Portas que têm um grupo próprio mas também ficam no grupo da aba onde aparecem (15/12/2026): a porta de Extras mora
     * em Avançado, mas a de Sistema existe para estar sempre à vista (diagnóstico e relato), então fica nos dois.
     */
    val TAMBEM_NO_GRUPO_DA_ABA: Set<String> = setOf("extras_titulo")

    /**
     * Títulos que não são um ajuste: portas que levam a outra aba, avisos de estado ("ligado", "liberado"), textos de
     * apoio ou rótulos de botão dentro de uma linha. Não ganham grupo.
     */
    val NAO_SAO_AJUSTE: Set<String> = setOf(
        "acess_config_texto",
        "cl_ocultar_perde",
        "st_sem",
        "cfg3_porta_casa_rede",
        "cfg3_mais_ajustes",
        "famc_ligado",
        "tvc_casa_titulo",
        "cfg_vpn_conectada",
        "cl_liberado",
        "slk_cartao",
        "energy_range",
        "si_desfazer",
    )

    fun grupoDoTitulo(nome: String): Grupo? = POR_TITULO[nome]
    fun grupoDaChave(chave: String): Grupo? = POR_CHAVE_EXTRAS[chave]
}
